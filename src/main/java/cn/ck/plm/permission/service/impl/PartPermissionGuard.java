/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.service.impl;

import cn.ck.plm.permission.mapper.PermissionTargetMapper;
import cn.ck.plm.permission.model.Action;
import cn.ck.plm.permission.service.api.PermissionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 零部件附属写操作（BOM、替代、快照、关联、AML/AVL 等）的权限守卫。
 *
 * <p>这些接口的目标 oid 往往是 BOM 行 / 关联行 / 替代行而非零件主对象，注解
 * {@code @RequirePermission} 无法从入参直接解析到零件。这里统一把附属对象反查回
 * 所属零件主对象，再走 {@link PermissionService#can(String, String, Action)} 判定，
 * 规则与零件自身写接口完全一致（管理员 / 系统身份 / 开关关闭放行）。
 */
@Service
public class PartPermissionGuard {

    private static final Logger log = LoggerFactory.getLogger(PartPermissionGuard.class);

    private final PermissionService permissionService;
    private final PermissionTargetMapper targetMapper;

    public PartPermissionGuard(PermissionService permissionService,
                               PermissionTargetMapper targetMapper) {
        this.permissionService = permissionService;
        this.targetMapper = targetMapper;
    }

    /** 当前用户对指定零件主对象是否可执行 action */
    public boolean canPart(String partOid, Action action) {
        if (isBlank(partOid) || action == null) {
            return false;
        }
        try {
            return permissionService.can(partOid.trim(), "PART", action);
        } catch (Exception e) {
            log.warn("零件权限判定失败（按无权限处理）: part={}, action={}, err={}",
                    partOid, action, e.getMessage());
            return false;
        }
    }

    public boolean canEditPart(String partOid) {
        return canPart(partOid, Action.EDIT);
    }

    /** 按零件迭代 oid 判 EDIT */
    public boolean canEditIteration(String partIterationOid) {
        return canEditByPart(targetMapper::selectPartOidByIterationOid, partIterationOid, "iteration");
    }

    public boolean canEditBomLink(String bomLinkOid) {
        return canEditByPart(targetMapper::selectPartOidByBomLinkOid, bomLinkOid, "bomLink");
    }

    public boolean canEditBomSubstitute(String substituteOid) {
        return canEditByPart(targetMapper::selectPartOidByBomSubstituteOid, substituteOid, "bomSubstitute");
    }

    public boolean canEditBomSubstituteGroup(String groupOid) {
        return canEditByPart(targetMapper::selectPartOidByBomSubstituteGroupOid, groupOid, "bomSubstituteGroup");
    }

    public boolean canEditBomSnapshot(String snapshotOid) {
        return canEditByPart(targetMapper::selectPartOidByBomSnapshotOid, snapshotOid, "bomSnapshot");
    }

    public boolean canEditDocPartLink(String linkOid) {
        return canEditByPart(targetMapper::selectPartOidByDocPartLinkOid, linkOid, "docPartLink");
    }

    public boolean canEditEngDocPartLink(String linkOid) {
        return canEditByPart(targetMapper::selectPartOidByEngDocPartLinkOid, linkOid, "engDocPartLink");
    }

    public boolean canEditAml(String amlOid) {
        return canEditByPart(targetMapper::selectPartOidByAmlOid, amlOid, "aml");
    }

    public boolean canEditAvl(String avlOid) {
        return canEditByPart(targetMapper::selectPartOidByAvlOid, avlOid, "avl");
    }

    public boolean canEditAlternateLink(String linkOid) {
        return canEditByPart(targetMapper::selectPartOidByAlternateLinkOid, linkOid, "alternateLink");
    }

    private boolean canEditByPart(java.util.function.Function<String, String> resolver,
                                  String oid, String kind) {
        if (isBlank(oid)) {
            return false;
        }
        String partOid;
        try {
            partOid = resolver.apply(oid.trim());
        } catch (Exception e) {
            log.warn("反查零件主对象失败（按无权限处理）: kind={}, oid={}, err={}",
                    kind, oid, e.getMessage());
            return false;
        }
        if (isBlank(partOid)) {
            return false;
        }
        return canEditPart(partOid);
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
