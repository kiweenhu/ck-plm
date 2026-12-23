/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.document.service.impl;

import cn.ck.plm.base.entity.IterationEntity;
import cn.ck.plm.base.entity.MasterEntity;
import cn.ck.plm.base.service.PdfThumbnailService;
import cn.ck.plm.base.service.api.LifecycleStatusService;
import cn.ck.plm.base.service.api.LifecycleTemplateService;
import cn.ck.plm.base.service.api.NumberService;
import cn.ck.plm.base.service.api.VersionRuleService;
import cn.ck.plm.base.service.impl.RevisionRuleGuard;
import cn.ck.plm.document.dto.EngineeringDocumentVO;
import cn.ck.plm.document.entity.EngDocPartLink;
import cn.ck.plm.document.entity.EngineeringDocument;
import cn.ck.plm.document.entity.EngineeringDocumentIteration;
import cn.ck.plm.document.mapper.EngineeringDocumentIterationMapper;
import cn.ck.plm.document.mapper.EngineeringDocumentMapper;
import cn.ck.plm.document.service.EngDocPartLinkService;
import cn.ck.plm.document.service.api.EngineeringDocumentService;
import cn.ck.plm.ecad.entity.EcadSchematic;
import cn.ck.plm.ecad.entity.PcbVisualization;
import cn.ck.plm.ecad.mapper.EcadSchematicMapper;
import cn.ck.plm.ecad.mapper.PcbVisualizationMapper;
import cn.ck.plm.softtype.entity.TypeDefinition;
import cn.ck.plm.base.entity.LifecycleStatus;
import cn.ck.plm.cls.service.api.ClsIbaDataService;
import cn.ck.plm.cls.service.impl.ClsIbaDataSupport;
import cn.ck.plm.softtype.dto.SoftTypeInstanceResult;
import cn.ck.plm.softtype.service.api.SoftTypeInstanceCapability;
import cn.ck.plm.softtype.service.api.TypeDefinitionService;
import cn.ck.plm.softtype.service.impl.IbaDataSupport;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * {@link EngineeringDocumentService} 默认实现。
 *
 * <p>创建流程与 {@code PartServiceImpl#create} 保持一致的编排顺序：
 * 编号生成 → 主对象落库 → 初始迭代（A.1）→ 版本规则解析 → 生命周期初始化 → 迭代落库。
 * 从而保证工程数据与 Part / Document 在版本、生命周期、编码上行为统一。
 */
@Service
public class EngineeringDocumentServiceImpl implements EngineeringDocumentService, SoftTypeInstanceCapability {

    private static final Logger log = LoggerFactory.getLogger(EngineeringDocumentServiceImpl.class);

    /** 分支标识：主线 */
    private static final String BRANCH_MASTER = "master";

    /** 无版本规则时的兜底大版本 */
    private static final String FALLBACK_REVISION = "A";

    /** 能力宿主 code（= type_definition.root_type_code） */
    private static final String HOST = "ENG_DOCUMENT";

    /** 实体 IBA 属性归属的实体类型编码 */
    private static final String IBA_ENTITY_TYPE = "ENG_DOCUMENT";

    private final EngineeringDocumentMapper engDocumentMapper;
    private final EngineeringDocumentIterationMapper iterationMapper;
    private final NumberService numberService;
    private final VersionRuleService versionRuleService;
    private final RevisionRuleGuard revisionRuleGuard;
    private final LifecycleTemplateService lifecycleTemplateService;
    /** 状态 code → 显示名（详情给"人看得懂"的那个字，见 LifecycleStatusService#displayName） */
    private final LifecycleStatusService lifecycleStatusService;
    private final TypeDefinitionService typeDefinitionService;
    private final IbaDataSupport ibaDataSupport;
    private final ClsIbaDataSupport clsIbaDataSupport;
    private final ClsIbaDataService clsIbaDataService;
    private final ObjectMapper objectMapper;
    private final EngDocPartLinkService engDocPartLinkService;
    /** 列表缩略图：主文件是 PDF 时取首页渲染成 PNG（原理图检入件就是这样展示的） */
    private final PdfThumbnailService pdfThumbnailService;
    /** 原理图镜像：PDF 导出的 oid 记在原理图上，不在工程数据迭代里 */
    private final EcadSchematicMapper ecadSchematicMapper;
    /** PCB 布局图：PDF 导出件记在 ck_pcb_visualization，作为 BRD 缩略图源文件 */
    private final PcbVisualizationMapper pcbVisualizationMapper;

    public EngineeringDocumentServiceImpl(EngineeringDocumentMapper engDocumentMapper,
                                          EngineeringDocumentIterationMapper iterationMapper,
                                          NumberService numberService,
                                          VersionRuleService versionRuleService,
                                          RevisionRuleGuard revisionRuleGuard,
                                          LifecycleTemplateService lifecycleTemplateService,
                                          LifecycleStatusService lifecycleStatusService,
                                          TypeDefinitionService typeDefinitionService,
                                          IbaDataSupport ibaDataSupport,
                                          ClsIbaDataSupport clsIbaDataSupport,
                                          ClsIbaDataService clsIbaDataService,
                                          ObjectMapper objectMapper,
                                          EngDocPartLinkService engDocPartLinkService,
                                          PdfThumbnailService pdfThumbnailService,
                                          EcadSchematicMapper ecadSchematicMapper,
                                          PcbVisualizationMapper pcbVisualizationMapper) {
        this.engDocumentMapper = engDocumentMapper;
        this.iterationMapper = iterationMapper;
        this.numberService = numberService;
        this.versionRuleService = versionRuleService;
        this.revisionRuleGuard = revisionRuleGuard;
        this.lifecycleTemplateService = lifecycleTemplateService;
        this.lifecycleStatusService = lifecycleStatusService;
        this.typeDefinitionService = typeDefinitionService;
        this.ibaDataSupport = ibaDataSupport;
        this.clsIbaDataSupport = clsIbaDataSupport;
        this.clsIbaDataService = clsIbaDataService;
        this.objectMapper = objectMapper;
        this.engDocPartLinkService = engDocPartLinkService;
        this.pdfThumbnailService = pdfThumbnailService;
        this.ecadSchematicMapper = ecadSchematicMapper;
        this.pcbVisualizationMapper = pcbVisualizationMapper;
    }

    // ==================== 能力宿主策略（SoftTypeInstanceCapability）====================

    @Override
    public String hostCode() {
        return HOST;
    }

    @Override
    public Set<SoftTypeInstanceCapability.Operation> supportedOperations() {
        return EnumSet.of(
                SoftTypeInstanceCapability.Operation.CREATE,
                SoftTypeInstanceCapability.Operation.READ,
                SoftTypeInstanceCapability.Operation.UPDATE);
    }

    @Override
    public SoftTypeInstanceResult createInstance(TypeDefinition type, Map<String, Object> payload) {
        EngineeringDocument document = objectMapper.convertValue(payload, EngineeringDocument.class);
        document.setTypeDefinitionCode(type.getCode());

        String ckfileOid = ibaDataSupport.getString(payload, "ckfileOid");
        String attachmentOid = ibaDataSupport.getString(payload, "attachmentOid");
        String cadName = ibaDataSupport.getString(payload, "cadName");
        String cadType = ibaDataSupport.getString(payload, "cadType");
        String cadTool = ibaDataSupport.getString(payload, "cadTool");
        String stepCkfileOid = ibaDataSupport.getString(payload, "stepCkfileOid");

        EngineeringDocument created = create(document, ckfileOid, attachmentOid, cadName, cadType, cadTool);

        EngineeringDocumentIteration latest = findLatestIteration(created.getOid());
        // 3D 检入时把同源 STEP 记录到迭代（轻量化实际读取它）
        if (latest != null && stepCkfileOid != null && !stepCkfileOid.isEmpty()) {
            latest.setStepCkfileOid(stepCkfileOid);
            latest.setUpdatedAt(java.time.LocalDateTime.now());
            iterationMapper.update(latest);
        }
        String iterationOid = latest != null ? latest.getOid() : created.getOid();
        clsIbaDataSupport.saveClsIbaValues(iterationOid, created.getClsOid(), payload);
        ibaDataSupport.saveIbaValues(IBA_ENTITY_TYPE, created.getOid(), payload);

        SoftTypeInstanceResult result = new SoftTypeInstanceResult();
        result.setOid(created.getOid());
        result.setNumber(created.getNumber());
        result.setName(created.getName());
        result.setIterationOid(iterationOid);
        result.setDisplayVersion(latest != null ? latest.getDisplayVersion() : null);
        result.setEntity(created);
        return result;
    }

    @Override
    public Object getInstance(String oid, Map<String, Object> params) {
        EngineeringDocument doc = findByOid(oid);
        if (doc == null) {
            return null;
        }
        Map<String, Object> result = objectMapper.convertValue(doc,
                new TypeReference<Map<String, Object>>() {});
        // 类型显示名：实体只有 typeDefinitionCode，没有 name。弹窗/列表用它展示真实软类型
        // （如 THREE_D → 三维数据），缺了会被前端兜底成「工程数据」。
        if (doc.getTypeDefinitionCode() != null) {
            TypeDefinition typeDef = typeDefinitionService.findByCode(doc.getTypeDefinitionCode());
            if (typeDef != null) {
                result.put("typeDefinitionName", typeDef.getName());
            }
        }
        // 指定 iterationOid 时返回该迭代，否则返回最新迭代
        String iterationOid = ibaDataSupport.getString(params, "iterationOid");
        EngineeringDocumentIteration iteration = iterationOid != null
                ? findIterationByOid(iterationOid)
                : findLatestIteration(oid);
        if (iteration != null) {
            result.put("iterationOid", iteration.getOid());
            result.put("revision", iteration.getRevision());
            result.put("iteration", iteration.getIteration());
            result.put("displayVersion", iteration.getDisplayVersion());
            result.put("checkedOut", iteration.isCheckedOut());
            result.put("checkedOutBy", iteration.getCheckedOutBy());
            result.put("checkedOutComment", iteration.getCheckedOutComment());
            // CAD 专有属性与 2D 制图属性（ck_eng_document_iteration 的真实列）
            result.put("ckfileOid", iteration.getCkfileOid());
            result.put("cadName", iteration.getCadName());
            result.put("cadType", iteration.getCadType());
            result.put("cadTool", iteration.getCadTool());
            result.put("sheetSize", iteration.getSheetSize());
            result.put("scale", iteration.getScale());
            result.put("sheetNumber", iteration.getSheetNumber());
            result.put("sheetCount", iteration.getSheetCount());
            result.put("projection", iteration.getProjection());
            result.put("author", iteration.getAuthor());
            result.put("material", iteration.getMaterial());
            result.put("weight", iteration.getWeight());
            if (iteration.getStatus() != null) {
                result.put("statusCode", iteration.getStatus().getCode());
                // 显示名走解析器：迭代上的 status 只带 code，直接 getDisplayName() 永远是 null
                result.put("statusName", lifecycleStatusService.displayName(
                        iteration.getLifecycleTemplateIterationOid(), iteration.getStatus().getCode()));
            }
            // 迭代级分类 IBA 属性值
            if (doc.getClsOid() != null) {
                Map<String, Object> clsIba = clsIbaDataService.getValues(iteration.getOid(), doc.getClsOid());
                if (clsIba != null) {
                    result.put("clsIba", clsIba);
                }
            }
        }
        return result;
    }

    @Override
    public Object updateInstance(String oid, Map<String, Object> body) {
        EngineeringDocument doc = objectMapper.convertValue(body, EngineeringDocument.class);
        doc.setOid(oid);
        // PATCH 语义：body 里未提供的主数据身份字段必须从 existing 回填，
        // 否则 update() 的全字段覆盖会把 name/type_definition_code/container_oid
        // 等写成 NULL，导致文档从产品数模列表（按 container_oid 过滤）消失。
        EngineeringDocument existing = engDocumentMapper.selectByOid(oid);
        if (existing != null) {
            if (doc.getName() == null) doc.setName(existing.getName());
            if (doc.getDescription() == null) doc.setDescription(existing.getDescription());
            if (doc.getTypeDefinitionCode() == null) doc.setTypeDefinitionCode(existing.getTypeDefinitionCode());
            if (doc.getContainerOid() == null) doc.setContainerOid(existing.getContainerOid());
            if (doc.getContainerType() == null) doc.setContainerType(existing.getContainerType());
            if (doc.getFolderOid() == null) doc.setFolderOid(existing.getFolderOid());
            if (doc.getStageOid() == null) doc.setStageOid(existing.getStageOid());
            if (doc.getClsOid() == null) doc.setClsOid(existing.getClsOid());
            if (doc.getNumber() == null) doc.setNumber(existing.getNumber());
            if (doc.getTenantOid() == null) doc.setTenantOid(existing.getTenantOid());
        }
        EngineeringDocument updated = update(doc);
        // 迭代级 CAD 专有 / 2D 制图属性（真实列，不属于 IBA，必须显式落库）
        EngineeringDocumentIteration attrs =
                objectMapper.convertValue(body, EngineeringDocumentIteration.class);
        updateLatestIterationAttributes(oid, attrs);
        // 分类 IBA（迭代级，entity_oid = 最新迭代 oid）
        EngineeringDocumentIteration latest = findLatestIteration(oid);
        String iterOid = latest != null ? latest.getOid() : oid;
        clsIbaDataSupport.saveClsIbaValues(iterOid, updated.getClsOid(), body);
        // 实体 IBA（合并保存，保留未提交字段）
        ibaDataSupport.mergeIbaValues(IBA_ENTITY_TYPE, oid, body);
        return updated;
    }

    // ==================== 创建 ====================

    @Override
    @Transactional
    public EngineeringDocument create(EngineeringDocument engDocument, String ckfileOid, String attachmentOid,
                                      String cadName, String cadType, String cadTool) {
        if (engDocument.getOid() == null || engDocument.getOid().isEmpty()) {
            engDocument.setOid(UUID.randomUUID().toString());
        }
        if (engDocument.getCreatedAt() == null) {
            engDocument.setCreatedAt(LocalDateTime.now());
        }
        if (engDocument.getUpdatedAt() == null) {
            engDocument.setUpdatedAt(LocalDateTime.now());
        }

        // 外键字段空字符串转 null，避免违反外键约束
        engDocument.setContainerOid(normalizeOid(engDocument.getContainerOid()));
        engDocument.setFolderOid(normalizeOid(engDocument.getFolderOid()));
        engDocument.setStageOid(normalizeOid(engDocument.getStageOid()));
        engDocument.setClsOid(normalizeOid(engDocument.getClsOid()));

        numberService.generateNumberIfNeeded(engDocument, engDocument.getTypeDefinitionCode());
        engDocumentMapper.insert(engDocument);

        EngineeringDocumentIteration iter = new EngineeringDocumentIteration();
        iter.setOid(UUID.randomUUID().toString());
        iter.setMasterOid(engDocument.getOid());
        iter.setIteration(1);
        iter.setLatest(true);
        iter.setCheckedOut(false);
        iter.setBranchId(BRANCH_MASTER);
        iter.setDeleteMark(false);
        iter.setCreatedAt(LocalDateTime.now());
        iter.setUpdatedAt(LocalDateTime.now());
        iter.setCreator(engDocument.getCreator());
        iter.setTenantOid(engDocument.getTenantOid());
        iter.setCkfileOid(normalizeOid(ckfileOid));
        iter.setCadName(cadName);
        iter.setCadType(cadType);
        iter.setCadTool(cadTool);

        // 大版本取自类型绑定的版本规则（与 Part / Document 一致）
        String versionRuleCode = versionRuleService.resolveVersionRuleCode(engDocument.getTypeDefinitionCode());
        if (versionRuleCode != null) {
            try {
                iter.setRevision(versionRuleService.getFirstRevision(versionRuleCode));
            } catch (Exception e) {
                log.warn("版本规则获取失败，使用默认 A: ruleCode={}, error={}", versionRuleCode, e.getMessage());
                iter.setRevision(FALLBACK_REVISION);
            }
        } else {
            iter.setRevision(FALLBACK_REVISION);
        }

        lifecycleTemplateService.initLifecycle(iter, engDocument.getTypeDefinitionCode());
        iterationMapper.insert(iter);

        return engDocument;
    }

    // ==================== MasterService 实现（版本工厂） ====================

    @Override
    public IterationEntity createInitialIteration(MasterEntity master) {
        EngineeringDocumentIteration iter = new EngineeringDocumentIteration();
        iter.setOid(UUID.randomUUID().toString());
        iter.setMasterOid(master.getOid());
        iter.setRevision(FALLBACK_REVISION);
        iter.setIteration(1);
        iter.setLatest(true);
        iter.setCheckedOut(false);
        iter.setBranchId(BRANCH_MASTER);
        iter.setCreatedAt(LocalDateTime.now());
        iter.setUpdatedAt(LocalDateTime.now());
        iter.setCreator(master.getCreator());
        iterationMapper.insert(iter);
        return iter;
    }

    @Override
    public IterationEntity createDerivedIteration(MasterEntity master, IterationEntity source) {
        EngineeringDocumentIteration src = (EngineeringDocumentIteration) source;
        EngineeringDocumentIteration derived = new EngineeringDocumentIteration();
        derived.setOid(UUID.randomUUID().toString());
        derived.setMasterOid(master.getOid());
        derived.setRevision(src.getRevision());
        derived.setIteration(src.getIteration());
        derived.setLatest(false);
        derived.setCheckedOut(false);
        derived.setDerivedFromOid(src.getOid());
        derived.setDerivedAt(LocalDateTime.now());
        derived.setBranchId(src.getBranchId() != null ? src.getBranchId() : BRANCH_MASTER);
        derived.setCreatedAt(LocalDateTime.now());
        derived.setUpdatedAt(LocalDateTime.now());
        // 继承 CAD 专有属性
        derived.setCkfileOid(src.getCkfileOid());
        derived.setStepCkfileOid(src.getStepCkfileOid());
        derived.setCadName(src.getCadName());
        derived.setCadType(src.getCadType());
        derived.setCadTool(src.getCadTool());
        derived.setSheetSize(src.getSheetSize());
        derived.setScale(src.getScale());
        derived.setSheetNumber(src.getSheetNumber());
        derived.setSheetCount(src.getSheetCount());
        derived.setProjection(src.getProjection());
        derived.setAuthor(src.getAuthor());
        derived.setMaterial(src.getMaterial());
        derived.setWeight(src.getWeight());
        iterationMapper.insert(derived);
        return derived;
    }

    @Override
    public void updateFrom(MasterEntity target, MasterEntity source) {
        if (source.getName() != null) target.setName(source.getName());
        if (source.getNumber() != null) target.setNumber(source.getNumber());
        if (source.getDescription() != null) target.setDescription(source.getDescription());
    }

    // ==================== 更新 ====================

    @Override
    @Transactional
    public EngineeringDocument update(EngineeringDocument engDocument) {
        EngineeringDocument existing = engDocumentMapper.selectByOid(engDocument.getOid());
        if (existing == null) {
            throw new IllegalArgumentException("工程数据不存在: " + engDocument.getOid());
        }
        // PATCH 语义：调用方（尤其检入流程）常只传 CAD 属性，未提供的主数据字段
        // 必须保留 existing 值，否则会把 container_oid/name/type_definition_code 写 NULL，
        // 导致文档从产品数模列表（按 container 过滤）消失。
        if (engDocument.getName() != null) existing.setName(engDocument.getName());
        if (engDocument.getDescription() != null) existing.setDescription(engDocument.getDescription());
        if (engDocument.getTypeDefinitionCode() != null) existing.setTypeDefinitionCode(engDocument.getTypeDefinitionCode());
        if (engDocument.getContainerOid() != null) existing.setContainerOid(normalizeOid(engDocument.getContainerOid()));
        if (engDocument.getContainerType() != null) existing.setContainerType(engDocument.getContainerType());
        if (engDocument.getFolderOid() != null) existing.setFolderOid(normalizeOid(engDocument.getFolderOid()));
        if (engDocument.getStageOid() != null) existing.setStageOid(normalizeOid(engDocument.getStageOid()));
        if (engDocument.getClsOid() != null) existing.setClsOid(normalizeOid(engDocument.getClsOid()));
        existing.setUpdater(engDocument.getUpdater());
        existing.setUpdatedAt(LocalDateTime.now());
        engDocumentMapper.update(existing);
        return existing;
    }

    @Override
    @Transactional
    public EngineeringDocument rename(String oid, String name) {
        EngineeringDocument existing = engDocumentMapper.selectByOid(oid);
        if (existing == null) {
            throw new IllegalArgumentException("工程数据不存在: " + oid);
        }
        existing.setName(name);
        existing.setUpdatedAt(LocalDateTime.now());
        engDocumentMapper.update(existing);
        return existing;
    }

    @Override
    @Transactional
    public EngineeringDocument move(String oid, String containerOid, String containerType,
                                    String folderOid, String stageOid) {
        EngineeringDocument existing = engDocumentMapper.selectByOid(oid);
        if (existing == null) {
            throw new IllegalArgumentException("工程数据不存在: " + oid);
        }
        if (containerOid != null) existing.setContainerOid(normalizeOid(containerOid));
        if (containerType != null) existing.setContainerType(containerType);
        if (folderOid != null) existing.setFolderOid(normalizeOid(folderOid));
        if (stageOid != null) existing.setStageOid(normalizeOid(stageOid));
        existing.setUpdatedAt(LocalDateTime.now());
        engDocumentMapper.update(existing);
        return existing;
    }

    // ==================== 删除 ====================

    /**
     * 被零件（含电子元器件）引用的工程数据不允许删除。
     *
     * <p>封装 / 图符 / Datasheet 一旦被零件 CAD 卡片关联（ck_eng_doc_part_link），
     * 删除会留下悬空引用。这里按主对象 oid 查全部引用，命中直接拒绝。
     */
    private void assertNotReferencedByPart(String engDocOid) {
        List<EngDocPartLink> refs = engDocPartLinkService.findByEngDocument(engDocOid);
        if (refs != null && !refs.isEmpty()) {
            throw new IllegalArgumentException("该对象已被 " + refs.size()
                    + " 个零件版本引用，请先解除关联后再删除");
        }
    }

    @Override
    @Transactional
    public void delete(String oid) {
        EngineeringDocument existing = engDocumentMapper.selectByOid(oid);
        if (existing == null) {
            return;
        }
        assertNotReferencedByPart(oid);
        for (EngineeringDocumentIteration iter : iterationMapper.selectByMasterOid(oid)) {
            iterationMapper.deleteByOid(iter.getOid());
        }
        engDocumentMapper.deleteByOid(oid);
    }

    @Override
    @Transactional
    public void deleteLatestIteration(String oid) {
        EngineeringDocumentIteration latest = iterationMapper.selectLatestByMasterOid(oid);
        if (latest == null) {
            return;
        }
        assertNotReferencedByPart(oid);
        iterationMapper.deleteByOid(latest.getOid());

        List<EngineeringDocumentIteration> remaining = iterationMapper.selectByMasterOid(oid);
        if (remaining == null || remaining.isEmpty()) {
            // 无剩余版本，删除主对象
            engDocumentMapper.deleteByOid(oid);
            return;
        }
        // 将剩余中最新的版本标记为 latest=true（查询按 revision/iteration 降序，取首条）
        EngineeringDocumentIteration newLatest = remaining.get(0);
        if (!newLatest.isLatest()) {
            newLatest.setLatest(true);
            newLatest.setUpdatedAt(LocalDateTime.now());
            iterationMapper.update(newLatest);
        }
    }

    @Override
    @Transactional
    public void setLifecycleStateInstance(String oid, String entityVersion, String targetStateCode,
                                          String migrateToTemplateIterationOid) {
        EngineeringDocument document = engDocumentMapper.selectByOid(oid);
        if (document == null) {
            throw new IllegalArgumentException("工程数据不存在: " + oid);
        }
        EngineeringDocumentIteration iter = resolveVersion(oid, entityVersion);
        // 同一个事务里先迁模板再设状态：中间失败一起回滚，不会出现"迁了模板、状态没设上"
        if (migrateToTemplateIterationOid != null && !migrateToTemplateIterationOid.trim().isEmpty()) {
            lifecycleTemplateService.rebindLifecycle(iter, migrateToTemplateIterationOid);
        }
        lifecycleTemplateService.moveToState(iter, targetStateCode);
        iter.setUpdatedAt(LocalDateTime.now());
        iterationMapper.update(iter);
        log.info("设置生命周期状态: engDocumentOid={}, version={}.{}, status={}", oid,
                iter.getRevision(), iter.getIteration(),
                iter.getStatus() != null ? iter.getStatus().getCode() : null);
    }

    @Override
    @Transactional
    public void resetLifecycleStateInstance(String oid, String entityVersion,
                                            String migrateToTemplateIterationOid) {
        EngineeringDocument document = engDocumentMapper.selectByOid(oid);
        if (document == null) {
            throw new IllegalArgumentException("工程数据不存在: " + oid);
        }
        EngineeringDocumentIteration iter = resolveVersion(oid, entityVersion);
        if (migrateToTemplateIterationOid != null && !migrateToTemplateIterationOid.trim().isEmpty()) {
            lifecycleTemplateService.rebindLifecycle(iter, migrateToTemplateIterationOid);
        }
        lifecycleTemplateService.moveToInitialState(iter);
        iter.setUpdatedAt(LocalDateTime.now());
        iterationMapper.update(iter);
        log.info("退回初始状态: engDocumentOid={}, version={}.{}, status={}", oid,
                iter.getRevision(), iter.getIteration(),
                iter.getStatus() != null ? iter.getStatus().getCode() : null);
    }

    @Override
    public String lifecycleTemplateIterationOfInstance(String oid, String entityVersion) {
        return resolveVersion(oid, entityVersion).getLifecycleTemplateIterationOid();
    }

    @Override
    @Transactional
    public void rebindLifecycleInstance(String oid, String entityVersion, String targetTemplateIterationOid) {
        EngineeringDocument document = engDocumentMapper.selectByOid(oid);
        if (document == null) {
            throw new IllegalArgumentException("工程数据不存在: " + oid);
        }
        EngineeringDocumentIteration iter = resolveVersion(oid, entityVersion);
        // 只换模板版本：状态由 rebindLifecycle 按 code 映射（新版没有同 code 就落到新版初始状态）
        lifecycleTemplateService.rebindLifecycle(iter, targetTemplateIterationOid);
        iter.setUpdatedAt(LocalDateTime.now());
        iterationMapper.update(iter);
        log.info("重置生命周期模板: engDocumentOid={}, version={}.{}, templateIteration={}, status={}", oid,
                iter.getRevision(), iter.getIteration(), iter.getLifecycleTemplateIterationOid(),
                iter.getStatus() != null ? iter.getStatus().getCode() : null);
    }

    /**
     * 取「该大版本当前的最新小版本」—— 流程针对的是大版本，落到具体版本时统一按这个口径解析。
     *
     * <p>{@code selectByMasterOid} 已按 revision、iteration 降序，故同大版本里第一条即最新小版本。
     */
    private EngineeringDocumentIteration resolveVersion(String masterOid, String entityVersion) {
        List<EngineeringDocumentIteration> all = iterationMapper.selectByMasterOid(masterOid);
        if (all == null || all.isEmpty()) {
            throw new IllegalStateException("工程数据没有可用版本: " + masterOid);
        }
        String want = entityVersion == null ? "" : entityVersion.trim();
        if (want.isEmpty()) {
            return all.get(0);
        }
        for (EngineeringDocumentIteration iter : all) {
            if (want.equalsIgnoreCase(iter.getRevision())) {
                return iter;
            }
        }
        throw new IllegalStateException("工程数据 " + masterOid + " 不存在大版本 " + want);
    }

    /** 新建视图版本（统一入口形态）：转调本宿主已有实现，供流程「object.promote」使用 */
    @Override
    @Transactional
    public void newViewVersionInstance(String oid) {
        newViewVersion(oid);
    }

    @Override
    @Transactional
    public void newViewVersion(String oid) {
        EngineeringDocument document = engDocumentMapper.selectByOid(oid);
        if (document == null) {
            throw new IllegalArgumentException("工程数据不存在: " + oid);
        }
        EngineeringDocumentIteration currentIter = iterationMapper.selectLatestByMasterOid(oid);
        if (currentIter == null) {
            throw new IllegalArgumentException("工程数据没有可用版本: " + oid);
        }
        // 检出中的工作副本不能作为修订基线（同文档：避免复制未定稿内容并留下孤版本）
        if (currentIter.isCheckedOut()) {
            throw new IllegalStateException(
                    "工程数据已被 " + currentIter.getCheckedOutBy() + " 检出，请先检入或取消检出后再修订");
        }
        // 版本规则用尽时不再回退字符顺延：通知租户管理员改规则，并阻止修订
        revisionRuleGuard.ensureRevisionAllowed(document.getTypeDefinitionCode(), currentIter.getRevision(),
                document.getNumber(), document.getName());
        // 当前生命周期状态是否允许修订（模板状态上的 revisable，配置缺失不阻断）
        lifecycleTemplateService.ensureRevisable(currentIter);

        // 1. 原最新版本 latest → false
        currentIter.setLatest(false);
        iterationMapper.update(currentIter);

        // 2. 创建新的大版本（revision+1，iteration=1）
        //    注意：ck_eng_document_iteration 无 view 列（与 ck_document_iteration 不同），故不做视图继承
        EngineeringDocumentIteration copy = new EngineeringDocumentIteration();
        copy.setOid(UUID.randomUUID().toString());
        copy.setMasterOid(oid);
        copy.setIteration(1);
        copy.setLatest(true);
        copy.setCheckedOut(false);
        copy.setBranchId(currentIter.getBranchId() != null ? currentIter.getBranchId() : BRANCH_MASTER);
        copy.setCreatedAt(LocalDateTime.now());
        copy.setUpdatedAt(LocalDateTime.now());
        copy.setCreator(currentIter.getCreator());
        copy.setTenantOid(currentIter.getTenantOid());
        copy.setLifecycleTemplateIterationOid(currentIter.getLifecycleTemplateIterationOid());
        // 修订出的新大版本要重新初始化生命周期：回到该对象固化模板的初始状态，不继承旧版本的状态。
        // 未绑定模板（历史数据）时保持原状态
        LifecycleStatus initialStatus = lifecycleTemplateService.initialStatus(
                currentIter.getLifecycleTemplateIterationOid());
        copy.setStatus(initialStatus != null ? initialStatus : currentIter.getStatus());
        if (initialStatus == null && currentIter.getLifecycleTemplateIterationOid() != null) {
            log.warn("修订未能解析模板初始状态，沿用原状态: engDocOid={}, templateIteration={}",
                    oid, currentIter.getLifecycleTemplateIterationOid());
        }
        // 继承 CAD 专有属性
        copy.setCkfileOid(currentIter.getCkfileOid());
        copy.setStepCkfileOid(currentIter.getStepCkfileOid());
        copy.setCadName(currentIter.getCadName());
        copy.setCadType(currentIter.getCadType());
        copy.setCadTool(currentIter.getCadTool());
        copy.setSheetSize(currentIter.getSheetSize());
        copy.setScale(currentIter.getScale());
        copy.setSheetNumber(currentIter.getSheetNumber());
        copy.setSheetCount(currentIter.getSheetCount());
        copy.setProjection(currentIter.getProjection());
        copy.setAuthor(currentIter.getAuthor());
        copy.setMaterial(currentIter.getMaterial());
        copy.setWeight(currentIter.getWeight());

        String versionRuleCode = versionRuleService.resolveVersionRuleCode(document.getTypeDefinitionCode());
        String nextRevision = null;
        if (versionRuleCode != null) {
            try {
                nextRevision = versionRuleService.getNextRevision(versionRuleCode, currentIter.getRevision());
            } catch (Exception e) {
                log.warn("版本规则获取下一版本失败，使用 char+1: ruleCode={}, error={}", versionRuleCode, e.getMessage());
            }
        }
        if (nextRevision == null) {
            char c = currentIter.getRevision() != null && !currentIter.getRevision().isEmpty()
                    ? currentIter.getRevision().charAt(0) : 'A';
            nextRevision = String.valueOf((char) (c + 1));
        }
        copy.setRevision(nextRevision);
        iterationMapper.insert(copy);

        log.info("新建视图版本成功: engDocOid={}, {}.{} -> {}.1", oid,
                currentIter.getRevision(), currentIter.getIteration(), copy.getRevision());
    }

    @Override
    public List<EngineeringDocumentVO> findVOsByFolder(String folderOid) {
        return toVOs(engDocumentMapper.selectByFolderOid(folderOid));
    }

    @Override
    public List<EngineeringDocumentVO> findVOsByType(String typeDefinitionCode) {
        return toVOs(engDocumentMapper.selectByTypeDefinitionCode(typeDefinitionCode));
    }

    /** 装配列表 VO：迭代 / 生命周期 / 类型名 / 缩略图 / ECAD 入口一次补齐，供文件夹与按类型查询复用 */
    private List<EngineeringDocumentVO> toVOs(List<EngineeringDocument> docs) {
        List<EngineeringDocumentVO> vos = new java.util.ArrayList<>();
        // 同一文件夹的工程数据通常共用模板：按模板子版本缓存"状态 → 可修订"
        Map<String, Map<String, Boolean>> revisableCache = new HashMap<>();
        for (EngineeringDocument doc : docs) {
            EngineeringDocumentVO vo = new EngineeringDocumentVO();
            vo.setOid(doc.getOid());
            vo.setName(doc.getName());
            vo.setDescription(doc.getDescription());
            vo.setCode(doc.getNumber());
            vo.setNumber(doc.getNumber());
            vo.setTypeDefinitionCode(doc.getTypeDefinitionCode());
            vo.setContainerOid(doc.getContainerOid());
            vo.setContainerType(doc.getContainerType());
            vo.setFolderOid(doc.getFolderOid());
            vo.setStageOid(doc.getStageOid());
            vo.setCreator(doc.getCreator());
            vo.setCreatedAt(doc.getCreatedAt() != null ? doc.getCreatedAt().toString() : null);
            vo.setUpdater(doc.getUpdater());
            vo.setUpdatedAt(doc.getUpdatedAt() != null ? doc.getUpdatedAt().toString() : null);

            TypeDefinition td = typeDefinitionService.findByCode(doc.getTypeDefinitionCode());
            if (td != null) {
                vo.setTypeDefinitionName(td.getName());
            }

            EngineeringDocumentIteration latestIter = iterationMapper.selectLatestByMasterOid(doc.getOid());
            // 原理图：先反查 ECAD 侧对象 —— 缩略图取 PDF 导出件（迭代主文件是 .dsn，浏览器显示不了），
            // 同时把原理图 oid 交给前端，作为 Design View 在线浏览的入口
            EcadSchematic schematic = null;
            if ("SCHEMATIC".equalsIgnoreCase(doc.getTypeDefinitionCode())) {
                schematic = ecadSchematicMapper.selectByEngDocumentOid(doc.getOid());
                if (schematic != null) {
                    vo.setEcadSchematicOid(schematic.getOid());
                }
            }
            // PCB 布局图：缩略图取检入时 pdf_out 导出的 PDF（可多页，PdfThumbnailService 取首页渲染）
            PcbVisualization pcbVisualization = null;
            if ("PCB_LAYOUT".equalsIgnoreCase(doc.getTypeDefinitionCode())) {
                pcbVisualization = pcbVisualizationMapper.selectLatestByEngDocument(doc.getOid());
            }
            if (latestIter != null) {
                vo.setIterationOid(latestIter.getOid());
                vo.setRevision(latestIter.getRevision());
                vo.setIteration(latestIter.getIteration());
                vo.setDisplayVersion(latestIter.getDisplayVersion());
                vo.setCheckedOut(latestIter.isCheckedOut());
                vo.setCheckedOutBy(latestIter.getCheckedOutBy());
                vo.setCheckedOutComment(latestIter.getCheckedOutComment());
                vo.setCheckedOutAt(latestIter.getCheckedOutAt() != null
                        ? latestIter.getCheckedOutAt().toString() : null);
                vo.setLatest(latestIter.isLatest());
                vo.setCkfileOid(latestIter.getCkfileOid());
                // 列表缩略图：优先用原理图/PCB 布局图的 PDF 导出件，其它类型退回主文件；
                // PDF 由后端取首页渲染成 PNG 并缓存
                String thumbSource = latestIter.getCkfileOid();
                if (schematic != null && schematic.getThumbnailCkfileOid() != null) {
                    thumbSource = schematic.getThumbnailCkfileOid();
                }
                if (pcbVisualization != null && pcbVisualization.getPdfCkfileOid() != null) {
                    thumbSource = pcbVisualization.getPdfCkfileOid();
                }
                if (thumbSource != null) {
                    vo.setThumbnailCkfileOid(pdfThumbnailService.ensureThumbnail(thumbSource));
                }
                vo.setCadName(latestIter.getCadName());
                vo.setCadType(latestIter.getCadType());
                vo.setCadTool(latestIter.getCadTool());
                if (latestIter.getStatus() != null) {
                    vo.setStatusCode(latestIter.getStatus().getCode());
                    // 显示名要走解析器：迭代上的 status 只带 code，界面显示用"草稿/已发布"
                    vo.setStatusName(lifecycleStatusService.displayName(
                            latestIter.getLifecycleTemplateIterationOid(), latestIter.getStatus().getCode()));
                    // 行内「修订」是否出现，由该状态在模板里的 revisable 决定（未知按允许）
                    Map<String, Boolean> flags = revisableCache.computeIfAbsent(
                            latestIter.getLifecycleTemplateIterationOid(),
                            lifecycleTemplateService::revisableFlags);
                    vo.setRevisable(flags.getOrDefault(latestIter.getStatus().getCode(), true));
                }
            }
            vos.add(vo);
        }
        return vos;
    }

    // ==================== 查询 ====================

    @Override
    public EngineeringDocument findByOid(String oid) {
        return oid != null ? engDocumentMapper.selectByOid(oid) : null;
    }

    @Override
    public List<EngineeringDocument> findByContainerOid(String containerOid) {
        return engDocumentMapper.selectByContainerOid(containerOid);
    }

    @Override
    public List<EngineeringDocument> findByContainerAndStage(String containerOid, String stageOid) {
        return engDocumentMapper.selectByContainerAndStage(containerOid, stageOid);
    }

    @Override
    public List<EngineeringDocument> findByFolder(String folderOid) {
        return engDocumentMapper.selectByFolderOid(folderOid);
    }

    @Override
    public List<EngineeringDocument> findByTypeDefinitionCode(String typeDefinitionCode) {
        return engDocumentMapper.selectByTypeDefinitionCode(typeDefinitionCode);
    }

    @Override
    public EngineeringDocumentIteration findLatestIteration(String masterOid) {
        return iterationMapper.selectLatestByMasterOid(masterOid);
    }

    @Override
    @Transactional
    public void updateLatestIterationAttributes(String masterOid, EngineeringDocumentIteration attributes) {
        if (attributes == null) return;
        EngineeringDocumentIteration latest = iterationMapper.selectLatestByMasterOid(masterOid);
        if (latest == null) return;

        if (attributes.getCadName() != null) latest.setCadName(attributes.getCadName());
        if (attributes.getCadType() != null) latest.setCadType(attributes.getCadType());
        if (attributes.getCadTool() != null) latest.setCadTool(attributes.getCadTool());
        if (attributes.getSheetSize() != null) latest.setSheetSize(attributes.getSheetSize());
        if (attributes.getScale() != null) latest.setScale(attributes.getScale());
        if (attributes.getSheetNumber() != null) latest.setSheetNumber(attributes.getSheetNumber());
        if (attributes.getSheetCount() != null) latest.setSheetCount(attributes.getSheetCount());
        if (attributes.getProjection() != null) latest.setProjection(attributes.getProjection());
        if (attributes.getAuthor() != null) latest.setAuthor(attributes.getAuthor());
        if (attributes.getMaterial() != null) latest.setMaterial(attributes.getMaterial());
        if (attributes.getWeight() != null) latest.setWeight(attributes.getWeight());
        if (attributes.getCkfileOid() != null) latest.setCkfileOid(attributes.getCkfileOid());
        if (attributes.getStepCkfileOid() != null) latest.setStepCkfileOid(attributes.getStepCkfileOid());

        latest.setUpdatedAt(LocalDateTime.now());
        iterationMapper.update(latest);
    }

    @Override
    public EngineeringDocumentIteration findIterationByOid(String iterationOid) {
        return iterationOid != null ? iterationMapper.selectByOid(iterationOid) : null;
    }

    @Override
    public List<EngineeringDocumentIteration> findIterationsByMaster(String masterOid) {
        return iterationMapper.selectByMasterOid(masterOid);
    }

    // ==================== 私有工具 ====================

    /** 空字符串外键 oid 转 null，避免违反外键约束 */
    private String normalizeOid(String oid) {
        if (oid == null) return null;
        String trimmed = oid.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
