/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.ecad.service.impl;

import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.bom.entity.BomLinks;
import cn.ck.plm.bom.mapper.BomLinksMapper;
import cn.ck.plm.document.entity.EngDocPartLink;
import cn.ck.plm.document.entity.EngineeringDocument;
import cn.ck.plm.document.mapper.EngineeringDocumentMapper;
import cn.ck.plm.document.service.EngDocPartLinkService;
import cn.ck.plm.ecad.dto.BomSyncItem;
import cn.ck.plm.ecad.entity.EcadSchematic;
import cn.ck.plm.part.entity.Part;
import cn.ck.plm.part.entity.PartIteration;
import cn.ck.plm.part.mapper.PartMapper;
import cn.ck.plm.part.service.api.PartService;
import cn.ck.plm.resource.entity.ResourceContainer;
import cn.ck.plm.resource.mapper.ResourceContainerMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 原理图检入 → PCBA 装配同步。
 *
 * <h3>业务口径（2026-12-12 用户提出）</h3>
 * <ol>
 *   <li>原理图首次检入时，创建一个<b>同名 PCBA</b>（{@code PART} 下的软类型 {@code PCBA}），
 *       归属与原理图相同的容器 / 文件夹，编号走 {@code PCBA} 类型绑定的编码规则；</li>
 *   <li>原理图作为 PCBA 的<b>说明关系</b>：{@code ck_eng_doc_part_link}，
 *       {@code linkType = SCHEMATIC}（前端显示「关联原理图」）；</li>
 *   <li>检入的 BOM 结构直接挂到 PCBA 迭代下：一行 = 一条 {@code ck_bom_links}，
 *       {@code Reference} 存位号串、{@code Quantity} 存数量，
 *       {@code Part} 列是电子元器件名称 —— 名称不存在则在企业资源库「元器件库」新建
 *       {@code ELECTRONIC} 零件；</li>
 *   <li>将来 PCB 布局图与 PCBA 的关系沿用同一张 link 表（{@code linkType = PCB_LAYOUT}）。</li>
 * </ol>
 *
 * <h3>重复检入</h3>
 * <p>PCBA 已存在则复用（按 {@code ck_eng_doc_part_link} 反查）；BOM 采用「整组替换」：
 * 只删 {@code source = ECAD} 的行再重建，用户手工补的行不会被冲掉。
 *
 * <p>全过程与检入在同一事务里：任何一步失败，迭代 / 缩略图 / BOM 一起回滚。
 */
@Component
public class PcbaAssemblySync {

    private static final Logger log = LoggerFactory.getLogger(PcbaAssemblySync.class);

    /** 生成的装配件类型（PART 之下的软类型） */
    public static final String TYPE_PCBA = "PCBA";
    /** 电子元器件类型（必须归档在企业资源库） */
    public static final String TYPE_ELECTRONIC = "ELECTRONIC";
    /** 企业资源库「元器件库」的容器 code */
    private static final String COMPONENT_LIB_CODE = "COMPONENT";
    private static final String CORP_RESOURCE = "CORP_RESOURCE";

    private final PartService partService;
    private final PartMapper partMapper;
    private final EngDocPartLinkService engDocPartLinkService;
    private final BomLinksMapper bomLinksMapper;
    private final ResourceContainerMapper resourceContainerMapper;
    private final EngineeringDocumentMapper engDocumentMapper;

    public PcbaAssemblySync(PartService partService,
                            PartMapper partMapper,
                            EngDocPartLinkService engDocPartLinkService,
                            BomLinksMapper bomLinksMapper,
                            ResourceContainerMapper resourceContainerMapper,
                            EngineeringDocumentMapper engDocumentMapper) {
        this.partService = partService;
        this.partMapper = partMapper;
        this.engDocPartLinkService = engDocPartLinkService;
        this.bomLinksMapper = bomLinksMapper;
        this.resourceContainerMapper = resourceContainerMapper;
        this.engDocumentMapper = engDocumentMapper;
    }

    /**
     * 对账入口：确保 PCBA 与「关联原理图」关系存在，并把本次 BOM 落成 PCBA 的 BOM 行。
     *
     * @param schematic  原理图（ECAD 侧）
     * @param items      本次检入的 BOM 行（可为空：只保证 PCBA 与关系）
     * @param engDocOid  原理图对应的平台工程数据 oid（{@code EcadEngDocSync#sync} 的返回值）
     * @param user       操作人
     * @return PCBA 主对象 oid；无法同步时返回 null
     */
    @Transactional
    public String sync(EcadSchematic schematic, List<BomSyncItem> items, String engDocOid, String user) {
        if (schematic == null || engDocOid == null || engDocOid.isBlank()) {
            return null;
        }
        EngineeringDocument engDoc = engDocumentMapper.selectByOid(engDocOid);
        if (engDoc == null) {
            log.warn("PCBA 同步跳过：工程数据不存在 engDocOid={}", engDocOid);
            return null;
        }

        Part pcba = ensurePcba(schematic, engDoc, user);
        PartIteration pcbaIteration = partService.findLatestIteration(pcba.getOid());
        if (pcbaIteration == null) {
            log.warn("PCBA 没有迭代，跳过 BOM 挂载: pcbaOid={}", pcba.getOid());
            return pcba.getOid();
        }
        ensureSchematicLink(engDocOid, pcbaIteration.getOid());
        syncBom(pcbaIteration, items, user);
        return pcba.getOid();
    }

    // ==================== PCBA 与关系 ====================

    /** 已有「关联原理图」关系则复用其零件，否则按原理图同名新建 PCBA */
    private Part ensurePcba(EcadSchematic schematic, EngineeringDocument engDoc, String user) {
        List<EngDocPartLink> links = engDocPartLinkService.findByEngDocument(engDoc.getOid());
        if (links != null) {
            for (EngDocPartLink link : links) {
                if (!EngDocPartLink.LINK_SCHEMATIC.equalsIgnoreCase(link.getLinkType())) {
                    continue;
                }
                Part part = resolvePart(link);
                if (part != null) {
                    return part;
                }
            }
        }

        Part pcba = new Part();
        pcba.setName(schematic.getName());
        pcba.setDescription("由原理图检入自动创建的 PCBA");
        pcba.setTypeDefinitionCode(TYPE_PCBA);
        pcba.setContainerOid(engDoc.getContainerOid());
        pcba.setContainerType(engDoc.getContainerType());
        pcba.setFolderOid(schematic.getFolderOid());
        pcba.setTenantOid(TenantContext.get());
        pcba.setCreator(user);
        // 自动生成的 PCBA 默认单位取 ea（个/件）：与 BOM 行默认单位、产品级根部件一致，
        // 否则物料清单的「单位」列会是空白（PartServiceImpl.create 会把 unit 原样写进迭代）。
        partService.create(pcba, null, null, "ea", "ECAD");
        log.info("原理图检入自动创建 PCBA: schematic={}, pcba={}, number={}",
                schematic.getNumber(), pcba.getOid(), pcba.getNumber());
        return pcba;
    }

    /** link 的 partIterationOid → 零件主对象（兼容早期把主对象 oid 写进该列的数据） */
    private Part resolvePart(EngDocPartLink link) {
        if (link == null || link.getPartIterationOid() == null) {
            return null;
        }
        PartIteration iteration = partService.findIterationByOid(link.getPartIterationOid());
        if (iteration != null && iteration.getMasterOid() != null) {
            return partService.findByOid(iteration.getMasterOid());
        }
        return partService.findByOid(link.getPartIterationOid());
    }

    /** 原理图 → PCBA 的说明关系；服务层按 (零件迭代, linkType) 幂等，重复调用只会更新那一条 */
    private void ensureSchematicLink(String engDocOid, String pcbaIterationOid) {
        EngDocPartLink link = new EngDocPartLink();
        link.setEngDocumentOid(engDocOid);
        link.setPartIterationOid(pcbaIterationOid);
        link.setAssocType(EngDocPartLink.ASSOC_CONTENT);
        link.setLinkType(EngDocPartLink.LINK_SCHEMATIC);
        link.setAssocSource("DERIVED");
        link.setPrimary(false);
        link.setSortOrder(0);
        engDocPartLinkService.create(link);
    }

    // ==================== BOM ====================

    private void syncBom(PartIteration pcbaIteration, List<BomSyncItem> items, String user) {
        if (items == null || items.isEmpty()) {
            return;
        }
        String parentIterationOid = pcbaIteration.getOid();
        // 只替换上一次 ECAD 同步产生的行；手工补的行保持不动
        bomLinksMapper.deleteByParentIterationAndSource(parentIterationOid, BomLinks.SOURCE_ECAD);

        Integer maxLine = bomLinksMapper.selectMaxLineNumber(parentIterationOid);
        int line = maxLine == null ? 0 : maxLine;
        int written = 0;
        for (BomSyncItem item : items) {
            String partName = resolvePartName(item);
            if (partName == null) {
                log.warn("BOM 行缺少元器件名称（Part 列），跳过: reference={}", item.getReference());
                continue;
            }
            Part child = ensureElectronicPart(partName, user);
            PartIteration childIteration = partService.findLatestIteration(child.getOid());

            LocalDateTime now = LocalDateTime.now();
            BomLinks row = new BomLinks();
            row.setParentIterationOid(parentIterationOid);
            row.setChildPartOid(child.getOid());
            row.setChildIterationOid(childIteration != null ? childIteration.getOid() : null);
            row.setResolvedIterationOid(childIteration != null ? childIteration.getOid() : null);
            row.setQuantity(item.getQuantity() != null ? item.getQuantity().doubleValue() : 1d);
            row.setUnit("EA");
            row.setLineNumber(++line);
            row.setReference(item.getReference());
            row.setCode(child.getNumber());
            row.setName(child.getName());
            row.setSource(BomLinks.SOURCE_ECAD);
            row.setTenantOid(TenantContext.get());
            row.setCreator(user);
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            bomLinksMapper.insert(row);
            written++;
        }
        log.info("PCBA BOM 同步完成: pcbaIteration={}, 写入 {} 行（BOM 共 {} 行）",
                parentIterationOid, written, items.size());
    }

    /**
     * BOM 的 Part 列即元器件名称；旧插件只发 value / partNumber，按此顺序兜底。
     */
    private String resolvePartName(BomSyncItem item) {
        if (item == null) return null;
        if (notBlank(item.getPartName())) return item.getPartName().trim();
        if (notBlank(item.getValue())) return item.getValue().trim();
        if (notBlank(item.getPartNumber())) return item.getPartNumber().trim();
        return null;
    }

    /**
     * 按名称匹配电子元器件；不存在则在「元器件库」新建（{@code ELECTRONIC} 类型强制归档企业资源库，
     * 见 {@code PartServiceImpl#create}）。
     */
    private Part ensureElectronicPart(String name, String user) {
        Part existing = partMapper.selectByTypeAndName(TYPE_ELECTRONIC, name);
        if (existing != null) {
            return existing;
        }
        ResourceContainer library = resourceContainerMapper.selectByCode(COMPONENT_LIB_CODE, TenantContext.get());
        if (library == null) {
            throw new IllegalStateException(
                    "未找到企业资源库「元器件库」（code=" + COMPONENT_LIB_CODE + "），无法创建电子元器件: " + name);
        }
        Part part = new Part();
        part.setName(name);
        part.setTypeDefinitionCode(TYPE_ELECTRONIC);
        part.setContainerOid(library.getOid());
        part.setContainerType(CORP_RESOURCE);
        part.setTenantOid(TenantContext.get());
        part.setCreator(user);
        partService.create(part, null, null, null, "ECAD");
        log.info("BOM 自动创建电子元器件: name={}, number={}, oid={}", name, part.getNumber(), part.getOid());
        return part;
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
