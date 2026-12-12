/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu
 */

package cn.ck.plm.ecad.service.impl;

import cn.ck.plm.base.service.api.NumberService;
import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.document.entity.EngineeringDocument;
import cn.ck.plm.document.entity.EngineeringDocumentIteration;
import cn.ck.plm.document.mapper.EngineeringDocumentIterationMapper;
import cn.ck.plm.document.mapper.EngineeringDocumentMapper;
import cn.ck.plm.document.service.api.EngineeringDocumentService;
import cn.ck.plm.ecad.entity.EcadProject;
import cn.ck.plm.ecad.entity.EcadSchematic;
import cn.ck.plm.ecad.entity.EcadSchematicIteration;
import cn.ck.plm.ecad.mapper.EcadProjectMapper;
import cn.ck.plm.ecad.mapper.EcadSchematicIterationMapper;
import cn.ck.plm.ecad.mapper.EcadSchematicMapper;
import cn.ck.plm.product.mapper.ProductLineMapper;
import cn.ck.plm.product.mapper.ProductModelMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * ECAD 原理图 → 工程数据（{@code ck_eng_document}，软类型 {@code SCHEMATIC}）同步器。
 *
 * <h3>为什么需要</h3>
 * <p>{@code SCHEMATIC} 在类型树里挂在 {@code ENG_DOCUMENT} 之下，交付件绑定
 * （{@code ck_deliverable_artifact_link} 的候选查询）、变更 / 问题对象、CAD 可视化等平台能力
 * 都只读 {@code ck_eng_document}。而 ECAD 模块历史上只写自己的
 * {@code ck_ecad_schematic} + {@code _iteration}，于是原理图检入后平台侧"查无此对象"。
 *
 * <h3>分工</h3>
 * <ul>
 *   <li>{@code ck_ecad_*}：电子设计数据 —— {@code .DSN} 主文件、BOM 快照、设计实例、同步日志；</li>
 *   <li>{@code ck_eng_document*}：平台对象身份 —— 编号、容器归属（系列 / 型号）、版本链、
 *       检出状态、生命周期，以及交付件 / 变更 / 问题可见性。</li>
 * </ul>
 * 两边版本一一对应（{@code ck_ecad_schematic_iteration.eng_iteration_oid} 指镜像迭代），
 * 由本类在每次原理图写操作后做一次幂等对账，缺则补、变则改、多余则删。
 *
 * <p>对账而非"只加不减"的价值：取消检出会物理删除派生的 ECAD 迭代，
 * 镜像必须在同一事务里跟着消失，否则工程数据侧会留下一个孤立的检出副本。
 */
@Component
public class EcadEngDocSync {

    private static final Logger log = LoggerFactory.getLogger(EcadEngDocSync.class);

    /** 工程数据软类型编码（宿主 ENG_DOCUMENT） */
    private static final String TYPE_CODE = "SCHEMATIC";

    /** 工程数据迭代上的 CAD 类型（与类型语义一致） */
    private static final String CAD_TYPE = "SCHEMATIC";

    /** 分支标识（与 EngineeringDocumentCheckoutProvider 一致） */
    private static final String BRANCH = "master";

    private final EcadSchematicMapper schematicMapper;
    private final EcadSchematicIterationMapper ecadIterationMapper;
    private final EngineeringDocumentService engDocumentService;
    private final EngineeringDocumentMapper engDocumentMapper;
    private final EngineeringDocumentIterationMapper engIterationMapper;
    private final EcadProjectMapper ecadProjectMapper;
    private final ProductLineMapper productLineMapper;
    private final ProductModelMapper productModelMapper;
    private final NumberService numberService;

    public EcadEngDocSync(EcadSchematicMapper schematicMapper,
                          EcadSchematicIterationMapper ecadIterationMapper,
                          EngineeringDocumentService engDocumentService,
                          EngineeringDocumentMapper engDocumentMapper,
                          EngineeringDocumentIterationMapper engIterationMapper,
                          EcadProjectMapper ecadProjectMapper,
                          ProductLineMapper productLineMapper,
                          ProductModelMapper productModelMapper,
                          NumberService numberService) {
        this.schematicMapper = schematicMapper;
        this.ecadIterationMapper = ecadIterationMapper;
        this.engDocumentService = engDocumentService;
        this.engDocumentMapper = engDocumentMapper;
        this.engIterationMapper = engIterationMapper;
        this.ecadProjectMapper = ecadProjectMapper;
        this.productLineMapper = productLineMapper;
        this.productModelMapper = productModelMapper;
        this.numberService = numberService;
    }

    /**
     * 幂等对账：确保原理图有一条对应的工程数据主对象，且每个 ECAD 迭代都有镜像迭代。
     *
     * @return 工程数据主对象 oid
     */
    @Transactional
    public String sync(EcadSchematic schematic, String user) {
        if (schematic == null || schematic.getOid() == null || schematic.getOid().isBlank()) {
            return null;
        }
        EngineeringDocument doc = ensureMaster(schematic, user);

        // 按版本升序处理：派生迭代要能取到来源迭代的镜像（生命周期状态等从来源继承）
        List<EcadSchematicIteration> ecadIterations =
                new ArrayList<>(ecadIterationMapper.selectByMasterOid(schematic.getOid()));
        ecadIterations.sort(Comparator
                .comparing((EcadSchematicIteration it) -> it.getRevision() != null ? it.getRevision() : "")
                .thenComparingInt(it -> it.getIteration()));

        List<EngineeringDocumentIteration> mirrors =
                new ArrayList<>(engIterationMapper.selectByMasterOid(doc.getOid()));

        // 未被任何 ECAD 迭代认领的镜像：首个版本（create 时自动建的那条）可直接接管
        Set<String> claimed = new HashSet<>();
        for (EcadSchematicIteration it : ecadIterations) {
            if (it.getEngIterationOid() != null && !it.getEngIterationOid().isBlank()) {
                claimed.add(it.getEngIterationOid());
            }
        }
        List<EngineeringDocumentIteration> unclaimed = new ArrayList<>();
        for (EngineeringDocumentIteration m : mirrors) {
            if (!claimed.contains(m.getOid())) {
                unclaimed.add(m);
            }
        }

        Map<String, String> engByEcad = new HashMap<>();
        for (EcadSchematicIteration iter : ecadIterations) {
            EngineeringDocumentIteration mirror = findMirror(mirrors, iter.getEngIterationOid());
            if (mirror == null && !unclaimed.isEmpty()) {
                mirror = unclaimed.remove(0);
            }
            boolean isNew = false;
            if (mirror == null) {
                isNew = true;
                mirror = new EngineeringDocumentIteration();
                mirror.setOid(UUID.randomUUID().toString());
                mirror.setMasterOid(doc.getOid());
            }
            applyFields(mirror, schematic, iter, engByEcad, user);
            if (isNew) {
                mirror.setStatus(inheritStatus(mirrors, iter, engByEcad));
                mirror.setLifecycleTemplateIterationOid(inheritLifecycleTemplate(mirrors, iter, engByEcad));
                engIterationMapper.insert(mirror);
                mirrors.add(mirror);
            } else {
                engIterationMapper.update(mirror);
            }
            engByEcad.put(iter.getOid(), mirror.getOid());
            if (!mirror.getOid().equals(iter.getEngIterationOid())) {
                iter.setEngIterationOid(mirror.getOid());
                ecadIterationMapper.update(iter);
            }
        }

        // 孤立镜像不在这里删：工程数据侧可能由其它入口（统一检出）产生迭代，
        // 按"没被 ECAD 认领"判定会把它们误删。取消检出由调用方显式 {@link #dropIteration}。
        log.debug("原理图同步完成: schematic={}, engDocument={}, 迭代={}",
                schematic.getOid(), doc.getOid(), ecadIterations.size());
        return doc.getOid();
    }

    /** 删除原理图派生迭代在工程数据侧的镜像（取消检出时调用，避免留下孤立副本） */
    @Transactional
    public void dropIteration(String engIterationOid) {
        if (engIterationOid == null || engIterationOid.isBlank()) {
            return;
        }
        engIterationMapper.deleteByOid(engIterationOid);
        log.info("原理图同步：删除工程数据迭代 {}", engIterationOid);
    }

    // ==================== 主对象 ====================

    private EngineeringDocument ensureMaster(EcadSchematic schematic, String user) {
        EngineeringDocument doc = null;
        if (schematic.getEngDocumentOid() != null && !schematic.getEngDocumentOid().isBlank()) {
            doc = engDocumentMapper.selectByOid(schematic.getEngDocumentOid());
        }
        LocalDateTime now = LocalDateTime.now();
        String tenantOid = schematic.getTenantOid() != null ? schematic.getTenantOid() : TenantContext.get();

        if (doc == null) {
            doc = new EngineeringDocument();
            // 编号不抄原理图的：原理图 number 是 Cadence 设计名（如 SCHEMATIC1），不是 PLM 编号。
            // 留空交给 EngineeringDocumentService#create —— 它按【类型绑定的编码规则】生成
            // （SCHEMATIC → ENG_DOC_NUMBER）。规则缺失时由 ensureRuleBasedNumber 兜底。
            doc.setName(schematic.getName());
            doc.setDescription(schematic.getDescription());
            doc.setTypeDefinitionCode(TYPE_CODE);
            doc.setFolderOid(schematic.getFolderOid());
            doc.setTenantOid(tenantOid);
            doc.setCreator(user != null ? user : schematic.getCreator());
            doc.setCreatedAt(now);
            doc.setUpdater(user);
            doc.setUpdatedAt(now);
            resolveContainer(doc, schematic.getProjectOid());

            doc = engDocumentService.create(doc, null, null, schematic.getName(), CAD_TYPE, schematic.getEdaTool());
            // 没有绑定编码规则时 create 会留下空编号：退回原理图编号，避免列表里编码列空白
            ensureRuleBasedNumber(doc, schematic, user, now);

            schematic.setEngDocumentOid(doc.getOid());
            schematic.setUpdater(user);
            schematic.setUpdatedAt(now);
            schematicMapper.update(schematic);
            log.info("原理图已登记为工程数据: schematic={}, engDocument={}, type={}",
                    schematic.getOid(), doc.getOid(), TYPE_CODE);
            return doc;
        }

        // 主数据跟随原理图（名称 / 描述 / 文件夹 / 首次缺失的容器归属）
        boolean changed = false;
        if (!equalsText(doc.getName(), schematic.getName())) {
            doc.setName(schematic.getName());
            changed = true;
        }
        if (!equalsText(doc.getDescription(), schematic.getDescription())) {
            doc.setDescription(schematic.getDescription());
            changed = true;
        }
        if (!equalsText(doc.getFolderOid(), schematic.getFolderOid())) {
            doc.setFolderOid(schematic.getFolderOid());
            changed = true;
        }
        if (doc.getContainerOid() == null || doc.getContainerOid().isBlank()) {
            resolveContainer(doc, schematic.getProjectOid());
            if (doc.getContainerOid() != null) {
                changed = true;
            }
        }
        if (changed) {
            doc.setUpdater(user);
            doc.setUpdatedAt(now);
            engDocumentMapper.update(doc);
        }
        // 旧链路把 Cadence 设计名当编号抄进了工程数据：按绑定规则纠正一次（幂等）
        ensureRuleBasedNumber(doc, schematic, user, now);
        return doc;
    }

    /**
     * 让工程数据编号遵循【类型绑定的编码规则】。
     *
     * <p>只处理"编号仍为空或仍等于原理图编号"的行 —— 即新建行和旧链路抄进来的设计名
     * （{@code SCHEMATIC1} 之类）。已经由规则生成的编号不覆盖：用户改了号 / 规则换了
     * 都不该在每次检出检入时被重置。规则缺失时退回原理图编号，只兜底不报错。
     */
    private void ensureRuleBasedNumber(EngineeringDocument doc, EcadSchematic schematic, String user, LocalDateTime now) {
        String current = doc.getNumber();
        boolean inherited = current == null || current.isBlank()
                || equalsText(current, schematic.getNumber());
        if (!inherited) {
            return;
        }
        String generated = null;
        try {
            generated = numberService.generateNumberForType(TYPE_CODE);
        } catch (Exception e) {
            log.warn("按类型绑定生成工程数据编号失败: type={}, {}", TYPE_CODE, e.getMessage());
        }
        String target = (generated != null && !generated.isBlank()) ? generated : schematic.getNumber();
        if (equalsText(current, target)) {
            return;
        }
        doc.setNumber(target);
        doc.setUpdater(user);
        doc.setUpdatedAt(now);
        engDocumentMapper.update(doc);
        log.info("工程数据编号已按绑定规则生成: engDocument={}, {} -> {}", doc.getOid(), current, target);
    }

    /** 原理图所属设计项目可能直接是产品系列 / 型号（当前 Cadence 插件就是这么传的） */
    private void resolveContainer(EngineeringDocument doc, String projectOid) {
        if (projectOid == null || projectOid.isBlank()) {
            return;
        }
        String candidate = projectOid;
        EcadProject project = ecadProjectMapper.selectByOid(projectOid);
        if (project != null && project.getRelatedProduct() != null && !project.getRelatedProduct().isBlank()) {
            candidate = project.getRelatedProduct();
        }
        try {
            if (productLineMapper.selectByOid(candidate) != null) {
                doc.setContainerOid(candidate);
                doc.setContainerType("PRODUCT_LINE");
                return;
            }
        } catch (Exception e) {
            log.debug("按产品系列解析容器失败: {}", candidate, e);
        }
        try {
            if (productModelMapper.selectByOid(candidate) != null) {
                doc.setContainerOid(candidate);
                doc.setContainerType("PRODUCT_MODEL");
            }
        } catch (Exception e) {
            log.debug("按产品型号解析容器失败: {}", candidate, e);
        }
    }

    // ==================== 迭代 ====================

    private void applyFields(EngineeringDocumentIteration mirror, EcadSchematic schematic,
                             EcadSchematicIteration iter, Map<String, String> engByEcad, String user) {
        LocalDateTime now = LocalDateTime.now();
        mirror.setRevision(iter.getRevision());
        mirror.setIteration(iter.getIteration());
        mirror.setDisplayVersion(iter.getRevision() + "." + iter.getIteration());
        mirror.setLatest(iter.isLatest());
        mirror.setCheckedOut(iter.isCheckedOut());
        mirror.setCheckedOutBy(iter.getCheckedOutBy());
        mirror.setCheckedOutComment(iter.getCheckedOutComment());
        mirror.setCheckedOutAt(iter.isCheckedOut()
                ? (iter.getUpdatedAt() != null ? iter.getUpdatedAt() : now) : null);
        mirror.setDerivedFromOid(iter.getDerivedFromOid() != null
                ? engByEcad.get(iter.getDerivedFromOid()) : null);
        mirror.setDerivedAt(iter.getDerivedAt());
        mirror.setCkfileOid(iter.getCkfileOid());
        mirror.setCadName(schematic.getName());
        mirror.setCadType(CAD_TYPE);
        mirror.setCadTool(schematic.getEdaTool());
        mirror.setSheetCount(iter.getSheetCount());
        mirror.setTenantOid(iter.getTenantOid() != null ? iter.getTenantOid()
                : (schematic.getTenantOid() != null ? schematic.getTenantOid() : TenantContext.get()));
        if (mirror.getBranchId() == null) {
            mirror.setBranchId(BRANCH);
        }
        if (mirror.getCreatedAt() == null) {
            mirror.setCreatedAt(iter.getCreatedAt() != null ? iter.getCreatedAt() : now);
        }
        if (mirror.getCreator() == null) {
            mirror.setCreator(iter.getCreator() != null ? iter.getCreator() : user);
        }
        mirror.setDeleteMark(false);
        mirror.setUpdater(user);
        mirror.setUpdatedAt(now);
    }

    private EngineeringDocumentIteration findMirror(List<EngineeringDocumentIteration> mirrors, String oid) {
        if (oid == null || oid.isBlank()) {
            return null;
        }
        for (EngineeringDocumentIteration m : mirrors) {
            if (oid.equals(m.getOid())) {
                return m;
            }
        }
        return null;
    }

    /** 派生迭代的生命周期状态取自其来源版本的镜像；找不到来源就留空（不伪造状态） */
    private cn.ck.plm.base.entity.LifecycleStatus inheritStatus(
            List<EngineeringDocumentIteration> mirrors, EcadSchematicIteration iter,
            Map<String, String> engByEcad) {
        EngineeringDocumentIteration source = sourceMirror(mirrors, iter, engByEcad);
        return source != null ? source.getStatus() : null;
    }

    private String inheritLifecycleTemplate(
            List<EngineeringDocumentIteration> mirrors, EcadSchematicIteration iter,
            Map<String, String> engByEcad) {
        EngineeringDocumentIteration source = sourceMirror(mirrors, iter, engByEcad);
        return source != null ? source.getLifecycleTemplateIterationOid() : null;
    }

    private EngineeringDocumentIteration sourceMirror(
            List<EngineeringDocumentIteration> mirrors, EcadSchematicIteration iter,
            Map<String, String> engByEcad) {
        if (iter.getDerivedFromOid() == null) {
            return null;
        }
        String sourceMirrorOid = engByEcad.get(iter.getDerivedFromOid());
        if (sourceMirrorOid == null) {
            return null;
        }
        return findMirror(mirrors, sourceMirrorOid);
    }

    private boolean equalsText(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
