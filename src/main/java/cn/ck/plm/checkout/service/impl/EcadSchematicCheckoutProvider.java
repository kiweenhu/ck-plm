/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu
 */

package cn.ck.plm.checkout.service.impl;

import cn.ck.plm.base.entity.UserActivity;
import cn.ck.plm.base.mapper.UserActivityMapper;
import cn.ck.plm.checkout.dto.CheckoutVO;
import cn.ck.plm.checkout.service.api.CheckoutProvider;
import cn.ck.plm.document.entity.EngineeringDocument;
import cn.ck.plm.document.mapper.EngineeringDocumentMapper;
import cn.ck.plm.ecad.entity.EcadSchematic;
import cn.ck.plm.ecad.entity.EcadSchematicIteration;
import cn.ck.plm.ecad.mapper.EcadSchematicIterationMapper;
import cn.ck.plm.ecad.mapper.EcadSchematicMapper;
import cn.ck.plm.ecad.service.api.EcadSchematicService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * ECAD 原理图检出提供者 —— 将原理图（.DSN）接入统一检出体系。
 *
 * <p>声明为 Spring Bean 后由 CheckoutService / CheckoutOperationServiceImpl 自动发现，
 * entityType 为 {@code ECAD_SCHEMATIC}。检出/检入/取消的业务规则在
 * {@link EcadSchematicService} 中实现，本类做路由适配与"我的检出"查询。
 */
@Component
public class EcadSchematicCheckoutProvider implements CheckoutProvider {

    private static final Logger log = LoggerFactory.getLogger(EcadSchematicCheckoutProvider.class);

    private final EcadSchematicMapper schematicMapper;
    private final EcadSchematicIterationMapper iterationMapper;
    private final EcadSchematicService schematicService;
    private final UserActivityMapper activityMapper;
    private final EngineeringDocumentMapper engDocumentMapper;

    public EcadSchematicCheckoutProvider(EcadSchematicMapper schematicMapper,
                                         EcadSchematicIterationMapper iterationMapper,
                                         EcadSchematicService schematicService,
                                         UserActivityMapper activityMapper,
                                         EngineeringDocumentMapper engDocumentMapper) {
        this.schematicMapper = schematicMapper;
        this.iterationMapper = iterationMapper;
        this.schematicService = schematicService;
        this.activityMapper = activityMapper;
        this.engDocumentMapper = engDocumentMapper;
    }

    @Override
    public String getEntityType() {
        return "ECAD_SCHEMATIC";
    }

    @Override
    public String getEntityTypeName() {
        return "原理图";
    }

    /**
     * 「我的检出」不列原理图这一行。
     *
     * <p>原理图在平台对象模型里的身份由同步出的工程数据（{@code ck_eng_document}，
     * 软类型 {@code SCHEMATIC}）承载，检出时 {@code EcadEngDocSync} 会把
     * {@code checkedOut / checkedOutBy / checkedOutAt} 镜像过去 —— 同一对象在列表里
     * 由工程数据那一行代表即可（编号如 SCHEMATIC00006），两边都列就是同一个对象两行。
     * 检出 / 检入 / 取消检出本身仍走本提供者，不受影响。
     */
    @Override
    public boolean listedInMyCheckouts() {
        return false;
    }

    @Override
    public List<CheckoutVO> findCheckedOutByUser(String userOid) {
        List<CheckoutVO> result = new ArrayList<>();
        for (EcadSchematicIteration iter : iterationMapper.selectCheckedOutByUser(userOid)) {
            EcadSchematic schematic = schematicMapper.selectByOid(iter.getMasterOid());
            if (schematic == null) {
                continue;
            }
            CheckoutVO vo = new CheckoutVO();
            vo.setOid(schematic.getOid());
            vo.setName(schematic.getName());
            vo.setCode(resolveCode(schematic));
            vo.setEntityType(getEntityType());
            vo.setEntityTypeName(getEntityTypeName());
            vo.setDisplayVersion(iter.getRevision() + "." + iter.getIteration());
            vo.setCheckedOutBy(iter.getCheckedOutBy());
            vo.setCheckedOutComment(iter.getCheckedOutComment());
            vo.setCheckedOutAt(iter.getUpdatedAt() != null ? iter.getUpdatedAt().toString() : null);
            vo.setLinkPath("/ecad");
            result.add(vo);
        }
        return result;
    }

    /**
     * 检出列表里展示的「编码」。
     *
     * <p>优先取关联工程数据的编号：原理图在平台对象模型里的身份（编号 / 版本 / 生命周期）
     * 由 {@code ck_eng_document}（软类型 SCHEMATIC）承载，如 {@code SCHEMATIC00006}；
     * 而 {@code ck_ecad_schematic.number} 保存的是 Capture 侧设计编号/设计名
     * （常见与名称同值，如 {@code capture walkthrough 12_netlisting}），直接展示等于
     * 把名称当编码重复显示。尚未同步工程数据（老数据 / 回填前）才回落到它。
     */
    private String resolveCode(EcadSchematic schematic) {
        String engDocOid = schematic.getEngDocumentOid();
        if (engDocOid != null && !engDocOid.isBlank()) {
            EngineeringDocument engDoc = engDocumentMapper.selectByOid(engDocOid);
            if (engDoc != null && engDoc.getNumber() != null && !engDoc.getNumber().isBlank()) {
                return engDoc.getNumber();
            }
        }
        return schematic.getNumber();
    }

    @Override
    @Transactional
    public void checkout(String entityOid, String comment, String user) {
        schematicService.checkout(entityOid, comment, user);
        recordActivity(user, "检出原理图", schematicMapper.selectByOid(entityOid));
    }

    @Override
    @Transactional
    public void checkin(String entityOid, String user) {
        schematicService.checkin(entityOid, user);
        recordActivity(user, "检入原理图", schematicMapper.selectByOid(entityOid));
    }

    @Override
    @Transactional
    public void undoCheckout(String entityOid, String user) {
        schematicService.undoCheckout(entityOid, user);
        recordActivity(user, "取消检出原理图", schematicMapper.selectByOid(entityOid));
    }

    /** 记录操作日志（失败不阻断业务） */
    private void recordActivity(String user, String actionDesc, EcadSchematic schematic) {
        if (schematic == null) {
            return;
        }
        try {
            UserActivity activity = new UserActivity();
            activity.setOid(UUID.randomUUID().toString());
            activity.setUserOid(user);
            activity.setActivityType("OPERATION");
            activity.setActionDesc(actionDesc);
            activity.setTargetName((schematic.getNumber() != null ? schematic.getNumber() + " " : "")
                    + schematic.getName());
            activity.setTargetType("原理图");
            activity.setTargetPath("/ecad");
            activity.setResult("SUCCESS");
            activity.setCreator(user);
            activity.setUpdater(user);
            activityMapper.insert(activity);
        } catch (Exception e) {
            log.warn("记录操作日志失败[{}]: {}", actionDesc, e.getMessage());
        }
    }
}
