/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.checkout.service.impl;

import cn.ck.plm.base.entity.CKFile;
import cn.ck.plm.base.entity.UserActivity;
import cn.ck.plm.base.mapper.CKFileMapper;
import cn.ck.plm.base.mapper.UserActivityMapper;
import cn.ck.plm.base.service.api.LifecycleStatusService;
import cn.ck.plm.cad.entity.CadVisualization;
import cn.ck.plm.cad.mapper.CadVisualizationMapper;
import cn.ck.plm.checkout.dto.CheckoutVO;
import cn.ck.plm.checkout.service.api.CheckoutProvider;
import cn.ck.plm.document.entity.EngineeringDocument;
import cn.ck.plm.document.entity.EngineeringDocumentIteration;
import cn.ck.plm.document.mapper.EngineeringDocumentIterationMapper;
import cn.ck.plm.document.mapper.EngineeringDocumentMapper;
import cn.ck.plm.document.service.api.EngDocStructureService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 工程数据检出提供者 —— 处理工程数据（CAD 设计数据 / 封装 / 图符）的检出、检入与取消检出。
 *
 * <p>实现 {@link CheckoutProvider} 后由 {@code CheckoutService} 与
 * {@code CheckoutOperationServiceImpl} 自动发现并按 {@code entityType=ENG_DOCUMENT} 路由，
 * 无需修改任何聚合类。
 *
 * <p>行为与 {@code DocumentCheckoutProvider} 一致：检出时复制出同大版本的新小版本
 * （iteration+1，checkedOut=true，derivedFromOid 指向源版本），检入解除锁定，取消检出删除该副本。
 * 差异：{@code ck_eng_document_iteration} 无 view 列，故不继承视图；
 * 改为一并继承 CAD 专有属性（cadName / cadType / cadTool）与主文件。
 */
@Component
public class EngineeringDocumentCheckoutProvider implements CheckoutProvider {

    private static final Logger log = LoggerFactory.getLogger(EngineeringDocumentCheckoutProvider.class);

    /** 实体类型标识（与 /api/checkout/* 的 entityType 取值一致） */
    private static final String ENTITY_TYPE = "ENG_DOCUMENT";

    /** 实体类型中文名 */
    private static final String ENTITY_TYPE_NAME = "工程数据";

    /** 前端「我的检出」跳转路径（企业资源库；工程数据详情页尚未建立时退化为该列表页） */
    private static final String LINK_PATH = "/resource";

    /** 装配结构递归最大深度，防止循环引用导致无限展开 */
    private static final int MAX_STRUCTURE_DEPTH = 32;

    private final EngineeringDocumentMapper engDocumentMapper;
    private final EngineeringDocumentIterationMapper iterationMapper;
    private final UserActivityMapper activityMapper;
    private final EngDocStructureService structureService;
    /** 状态 code → 显示名（见 LifecycleStatusService#displayName） */
    private final LifecycleStatusService lifecycleStatusService;
    private final CKFileMapper ckFileMapper;
    private final CadVisualizationMapper cadVisualizationMapper;
    private final CheckoutTypeNameResolver typeNameResolver;

    public EngineeringDocumentCheckoutProvider(EngineeringDocumentMapper engDocumentMapper,
                                               EngineeringDocumentIterationMapper iterationMapper,
                                               UserActivityMapper activityMapper,
                                               EngDocStructureService structureService,
                                               LifecycleStatusService lifecycleStatusService,
                                               CKFileMapper ckFileMapper,
                                               CadVisualizationMapper cadVisualizationMapper,
                                               CheckoutTypeNameResolver typeNameResolver) {
        this.engDocumentMapper = engDocumentMapper;
        this.iterationMapper = iterationMapper;
        this.activityMapper = activityMapper;
        this.structureService = structureService;
        this.lifecycleStatusService = lifecycleStatusService;
        this.ckFileMapper = ckFileMapper;
        this.cadVisualizationMapper = cadVisualizationMapper;
        this.typeNameResolver = typeNameResolver;
    }

    @Override
    public String getEntityType() {
        return ENTITY_TYPE;
    }

    @Override
    public String getEntityTypeName() {
        return ENTITY_TYPE_NAME;
    }

    @Override
    public List<CheckoutVO> findCheckedOutByUser(String userOid) {
        List<CheckoutVO> result = new ArrayList<>();
        List<EngineeringDocumentIteration> checkedOutIters = iterationMapper.selectCheckedOutByUser(userOid);
        for (EngineeringDocumentIteration iter : checkedOutIters) {
            EngineeringDocument doc = engDocumentMapper.selectByOid(iter.getMasterOid());
            if (doc == null) continue;
            CheckoutVO vo = new CheckoutVO();
            vo.setOid(doc.getOid());
            vo.setName(doc.getName());
            vo.setCode(doc.getNumber());
            vo.setEntityType(ENTITY_TYPE);
            vo.setEntityTypeName(typeNameResolver.resolve(
                    doc.getTypeDefinitionCode(), doc.getTenantOid(), ENTITY_TYPE_NAME));
            vo.setDisplayVersion(iter.getRevision() + "." + iter.getIteration());
            vo.setCheckedOutBy(iter.getCheckedOutBy());
            vo.setCheckedOutComment(iter.getCheckedOutComment());
            LocalDateTime checkedAt = iter.getCheckedOutAt() != null ? iter.getCheckedOutAt() : iter.getUpdatedAt();
            vo.setCheckedOutAt(checkedAt != null ? checkedAt.toString() : null);
            if (iter.getStatus() != null) {
                vo.setStatusCode(iter.getStatus().getCode());
                // 不能取 getDisplayName()：迭代上的 status 只带 code，那样列表只会显示 code
                vo.setStatusName(lifecycleStatusService.displayName(
                        iter.getLifecycleTemplateIterationOid(), iter.getStatus().getCode()));
            }
            vo.setLinkPath(LINK_PATH);
            // 填充数模源文件信息，供插件做本地缓存存在性 / digest 增量更新判断
            if (iter.getCkfileOid() != null && !iter.getCkfileOid().isEmpty()) {
                CKFile src = ckFileMapper.selectByOid(iter.getCkfileOid());
                if (src != null) {
                    vo.setCkfileOid(src.getOid());
                    vo.setFileName(src.getFileName());
                    vo.setDigest(src.getDigest());
                }
            }
            // 缩略图：优先取检出副本自己的转换记录，没有再沿 derivedFromOid 复用源版本
            CadVisualization vis = cadVisualizationMapper.selectLatestByIteration(iter.getOid());
            if ((vis == null || vis.getThumbnailCkfileOid() == null || vis.getThumbnailCkfileOid().isEmpty())
                    && iter.getDerivedFromOid() != null && !iter.getDerivedFromOid().isEmpty()) {
                vis = cadVisualizationMapper.selectLatestByIteration(iter.getDerivedFromOid());
            }
            if (vis != null && vis.getThumbnailCkfileOid() != null && !vis.getThumbnailCkfileOid().isEmpty()) {
                vo.setThumbnailCkfileOid(vis.getThumbnailCkfileOid());
            }
            result.add(vo);
        }
        return result;
    }

    @Override
    @Transactional
    public void checkout(String entityOid, String comment, String user) {
        EngineeringDocument doc = engDocumentMapper.selectByOid(entityOid);
        if (doc == null) {
            throw new IllegalArgumentException("工程数据不存在: " + entityOid);
        }

        List<String> masters = new ArrayList<>();
        masters.add(entityOid);
        EngineeringDocumentIteration rootIter = iterationMapper.selectLatestByMasterOid(entityOid);
        if (rootIter != null) {
            masters.addAll(descendantMasters(rootIter.getOid()));
        }

        int success = 0;
        for (String master : masters) {
            if (checkoutOne(master, comment, user, master.equals(entityOid))) {
                success++;
            }
        }
        log.info("工程数据检出完成: root={}, 涉及={}, 成功={}, user={}",
                entityOid, masters.size(), success, user);
        recordActivity(user, "检出工程数据", doc);
    }

    /** 检出单个工程文档；strict=true 时任何异常都抛出，子件失败则跳过 */
    private boolean checkoutOne(String entityOid, String comment, String user, boolean strict) {
        EngineeringDocument doc = engDocumentMapper.selectByOid(entityOid);
        if (doc == null) {
            if (strict) throw new IllegalArgumentException("工程数据不存在: " + entityOid);
            log.warn("跳过装配子件检出：工程数据不存在 {}", entityOid);
            return false;
        }
        EngineeringDocumentIteration currentIter = iterationMapper.selectLatestByMasterOid(entityOid);
        if (currentIter == null) {
            if (strict) throw new IllegalArgumentException("工程数据没有可用版本: " + entityOid);
            log.warn("跳过装配子件检出：没有可用版本 {}", entityOid);
            return false;
        }
        if (currentIter.isCheckedOut()) {
            if (strict) {
                throw new IllegalStateException(
                    "工程数据已被 " + currentIter.getCheckedOutBy() + " 检出，检出注释: " +
                    (currentIter.getCheckedOutComment() != null ? currentIter.getCheckedOutComment() : "无")
                );
            }
            log.warn("跳过装配子件检出：已被 {} 检出 {}", currentIter.getCheckedOutBy(), entityOid);
            return false;
        }

        currentIter.setLatest(false);
        currentIter.setUpdatedAt(LocalDateTime.now());
        iterationMapper.update(currentIter);

        EngineeringDocumentIteration copy = new EngineeringDocumentIteration();
        copy.setOid(UUID.randomUUID().toString());
        copy.setMasterOid(currentIter.getMasterOid());
        copy.setRevision(currentIter.getRevision());
        // iteration 为 null 时自动拆箱会 NPE 并冒泡成 500，按首个迭代处理
        Integer currentIteration = currentIter.getIteration();
        copy.setIteration(currentIteration == null ? 1 : currentIteration + 1);
        copy.setLatest(true);
        copy.setCheckedOut(true);
        copy.setCheckedOutBy(user);
        copy.setCheckedOutComment(comment);
        copy.setCheckedOutAt(LocalDateTime.now());
        copy.setDerivedFromOid(currentIter.getOid());
        copy.setDerivedAt(LocalDateTime.now());
        copy.setBranchId(currentIter.getBranchId() != null ? currentIter.getBranchId() : "master");
        copy.setCreatedAt(LocalDateTime.now());
        copy.setUpdatedAt(LocalDateTime.now());
        copy.setCreator(currentIter.getCreator());
        copy.setTenantOid(currentIter.getTenantOid());
        copy.setStatus(currentIter.getStatus());
        copy.setLifecycleTemplateIterationOid(currentIter.getLifecycleTemplateIterationOid());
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
        iterationMapper.insert(copy);

        log.info("工程数据检出成功: oid={}, {}.{} -> {}.{}, user={}", entityOid,
                currentIter.getRevision(), currentIter.getIteration(),
                copy.getRevision(), copy.getIteration(), user);
        return true;
    }

    /** 沿装配成员结构展开全部后代主对象；已检出子件按其来源版本继续下钻 */
    private List<String> descendantMasters(String structureIterationOid) {
        if (structureIterationOid == null) {
            return new ArrayList<>();
        }
        return structureService.expandDescendantMasters(structureIterationOid, MAX_STRUCTURE_DEPTH,
                master -> {
                    EngineeringDocumentIteration iter = iterationMapper.selectLatestByMasterOid(master);
                    if (iter == null) return null;
                    if (iter.isCheckedOut() && iter.getDerivedFromOid() != null) {
                        return iter.getDerivedFromOid();
                    }
                    return iter.getOid();
                });
    }

    @Override
    @Transactional
    public void undoCheckout(String entityOid, String user) {
        EngineeringDocument doc = engDocumentMapper.selectByOid(entityOid);
        if (doc == null) {
            throw new IllegalArgumentException("工程数据不存在: " + entityOid);
        }

        List<EngineeringDocumentIteration> allIters = iterationMapper.selectByMasterOid(entityOid);
        EngineeringDocumentIteration checkedOutIter = null;
        for (EngineeringDocumentIteration iter : allIters) {
            if (iter.isCheckedOut() && iter.isLatest() && iter.getDerivedFromOid() != null) {
                checkedOutIter = iter;
                break;
            }
        }
        if (checkedOutIter == null) {
            throw new IllegalStateException("该工程数据未被检出: " + entityOid);
        }

        List<String> masters = new ArrayList<>();
        masters.add(entityOid);
        if (checkedOutIter.getDerivedFromOid() != null) {
            masters.addAll(descendantMasters(checkedOutIter.getDerivedFromOid()));
        }

        int success = 0;
        for (String master : masters) {
            if (undoOne(master, user, master.equals(entityOid))) {
                success++;
            }
        }
        log.info("工程数据取消检出完成: root={}, 涉及={}, 成功={}, user={}",
                entityOid, masters.size(), success, user);
        recordActivity(user, "取消检出", doc);
    }

    /** 非级联取消检出：只撤销本实体，不动装配子件（检入流程「未修改」模型使用） */
    @Override
    public void undoCheckoutSingle(String entityOid, String user) {
        EngineeringDocument doc = engDocumentMapper.selectByOid(entityOid);
        if (doc == null) {
            throw new IllegalArgumentException("工程数据不存在: " + entityOid);
        }
        undoOne(entityOid, user, true);
        recordActivity(user, "取消检出(单项)", doc);
    }

    /** 取消单个工程文档的检出；strict=true 时任何异常都抛出，子件失败则跳过 */
    private boolean undoOne(String entityOid, String user, boolean strict) {
        EngineeringDocument doc = engDocumentMapper.selectByOid(entityOid);
        if (doc == null) {
            if (strict) throw new IllegalArgumentException("工程数据不存在: " + entityOid);
            log.warn("跳过装配子件撤销检出：工程数据不存在 {}", entityOid);
            return false;
        }

        List<EngineeringDocumentIteration> allIters = iterationMapper.selectByMasterOid(entityOid);
        EngineeringDocumentIteration checkedOutIter = null;
        EngineeringDocumentIteration sourceIter = null;
        for (EngineeringDocumentIteration iter : allIters) {
            if (iter.isCheckedOut() && iter.isLatest() && iter.getDerivedFromOid() != null) {
                checkedOutIter = iter;
                sourceIter = iterationMapper.selectByOid(iter.getDerivedFromOid());
                break;
            }
        }
        if (checkedOutIter == null) {
            if (strict) throw new IllegalStateException("该工程数据未被检出: " + entityOid);
            log.warn("跳过装配子件撤销检出：未被检出 {}", entityOid);
            return false;
        }
        if (!user.equals(checkedOutIter.getCheckedOutBy())) {
            if (strict) {
                throw new IllegalStateException("只有检出人 " + checkedOutIter.getCheckedOutBy() + " 才能取消检出");
            }
            log.warn("跳过装配子件撤销检出：检出人是 {}", checkedOutIter.getCheckedOutBy());
            return false;
        }

        iterationMapper.deleteByOid(checkedOutIter.getOid());
        if (sourceIter != null) {
            sourceIter.setLatest(true);
            sourceIter.setUpdatedAt(LocalDateTime.now());
            iterationMapper.update(sourceIter);
        }

        log.info("工程数据取消检出成功: oid={}, user={}", entityOid, user);
        return true;
    }

    @Override
    @Transactional
    public void checkin(String entityOid, String user) {
        EngineeringDocument doc = engDocumentMapper.selectByOid(entityOid);
        if (doc == null) {
            throw new IllegalArgumentException("工程数据不存在: " + entityOid);
        }

        // 找到检出版本（checkedOut=true, latest=true, derivedFromOid 指向源版本）
        List<EngineeringDocumentIteration> allIters = iterationMapper.selectByMasterOid(entityOid);
        EngineeringDocumentIteration checkedOutIter = null;
        for (EngineeringDocumentIteration iter : allIters) {
            if (iter.isCheckedOut() && iter.isLatest() && iter.getDerivedFromOid() != null) {
                checkedOutIter = iter;
            }
        }

        if (checkedOutIter == null) {
            throw new IllegalStateException("该工程数据未被检出: " + entityOid);
        }
        if (!user.equals(checkedOutIter.getCheckedOutBy())) {
            throw new IllegalStateException("只有检出人 " + checkedOutIter.getCheckedOutBy() + " 才能检入");
        }

        // 解除检出锁定，将工作副本保存为正式的新版本
        checkedOutIter.setCheckedOut(false);
        checkedOutIter.setCheckedOutBy(null);
        checkedOutIter.setCheckedOutComment(null);
        checkedOutIter.setCheckedOutAt(null);
        checkedOutIter.setUpdatedAt(LocalDateTime.now());
        iterationMapper.update(checkedOutIter);

        log.info("工程数据检入成功: oid={}, version={}.{}, user={}", entityOid,
                checkedOutIter.getRevision(), checkedOutIter.getIteration(), user);

        recordActivity(user, "检入工程数据", doc);
    }

    /** 记录操作日志 */
    private void recordActivity(String user, String actionDesc, EngineeringDocument doc) {
        try {
            UserActivity activity = new UserActivity();
            activity.setOid(UUID.randomUUID().toString());
            activity.setUserOid(user);
            activity.setActivityType("OPERATION");
            activity.setActionDesc(actionDesc);
            activity.setTargetName((doc.getNumber() != null ? doc.getNumber() + " " : "") + doc.getName());
            activity.setTargetType(ENTITY_TYPE_NAME);
            activity.setTargetPath(LINK_PATH);
            activity.setResult("SUCCESS");
            activity.setCreator(user);
            activity.setUpdater(user);
            activityMapper.insert(activity);
        } catch (Exception e) {
            log.warn("记录操作日志失败[{}]: {}", actionDesc, e.getMessage());
        }
    }
}
