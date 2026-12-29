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
 * 工程数据（ENG_DOCUMENT 及其子类型）附属写操作的权限守卫。
 *
 * <p>轻量化转换、CAD 检入、ECAD 原理图、下载打包等接口的目标 oid 往往是迭代 /
 * 轻量化记录 / 原理图 / 文件而非工程数据主对象，注解 {@code @RequirePermission}
 * 无法从入参直接解析到容器。这里统一反查回工程数据主对象，再走
 * {@link PermissionService#can(String, String, Action)} 判定，规则与工程数据自身接口一致
 * （管理员 / 系统身份 / 开关关闭放行）。
 */
@Service
public class EngDocumentPermissionGuard {

    private static final Logger log = LoggerFactory.getLogger(EngDocumentPermissionGuard.class);

    private static final String TYPE = "ENG_DOCUMENT";

    private final PermissionService permissionService;
    private final PermissionTargetMapper targetMapper;

    public EngDocumentPermissionGuard(PermissionService permissionService,
                                      PermissionTargetMapper targetMapper) {
        this.permissionService = permissionService;
        this.targetMapper = targetMapper;
    }

    /** 当前用户对指定工程数据主对象是否可执行 action */
    public boolean canEngDoc(String engDocOid, Action action) {
        if (action == null) {
            return false;
        }
        if (isBlank(engDocOid)) {
            return isAdminBypass();
        }
        try {
            return permissionService.can(engDocOid.trim(), TYPE, action);
        } catch (Exception e) {
            log.warn("工程数据权限判定失败（按无权限处理）: engDoc={}, action={}, err={}",
                    engDocOid, action, e.getMessage());
            return false;
        }
    }

    /** 按工程数据迭代 oid 判定 */
    public boolean canIteration(String iterationOid, Action action) {
        return canByResolved(targetMapper::selectEngDocOidByIterationOid, iterationOid, action, "iteration");
    }

    /** 按 CAD 轻量化记录 oid 判定 */
    public boolean canVisualization(String visualizationOid, Action action) {
        return canByResolved(targetMapper::selectEngDocOidByVisualizationOid, visualizationOid, action,
                "visualization");
    }

    /** 按 ECAD 原理图 oid 判定（反查其镜像工程数据主对象） */
    public boolean canSchematic(String schematicOid, Action action) {
        if (isBlank(schematicOid) || action == null) {
            return false;
        }
        String engDocOid;
        try {
            engDocOid = targetMapper.selectEngDocOidBySchematicOid(schematicOid.trim());
        } catch (Exception e) {
            log.warn("反查原理图对应工程数据失败（按无权限处理）: schematic={}, err={}",
                    schematicOid, e.getMessage());
            return false;
        }
        if (isBlank(engDocOid)) {
            // 兼容尚未同步镜像工程数据的历史数据
            try {
                return permissionService.can(schematicOid.trim(), "ECAD_SCHEMATIC", action);
            } catch (Exception e) {
                return false;
            }
        }
        return canEngDoc(engDocOid, action);
    }

    private boolean isAdminBypass() {
        return permissionService.isSystemPrincipal() || permissionService.isAdmin();
    }

    /** 按容器内 ENG_DOCUMENT 对象类型判定（创建工程数据时用） */
    public boolean canContainer(String containerOid, Action action) {
        if (isBlank(containerOid) || action == null) {
            return false;
        }
        try {
            return permissionService.canOnContainerType(containerOid.trim(), TYPE, action);
        } catch (Exception e) {
            log.warn("工程数据容器权限判定失败（按无权限处理）: container={}, action={}, err={}",
                    containerOid, action, e.getMessage());
            return false;
        }
    }

    /**
     * 按文件 oid 判定下载权限：文件归属工程数据或通用文档时校验对应对象的 DOWNLOAD；
     * 归属无法识别（其他领域文件）时不拦截。
     */
    public boolean canDownloadCkfile(String ckfileOid) {
        if (isBlank(ckfileOid)) {
            return true;
        }
        try {
            String engDocOid = targetMapper.selectEngDocOidByCkfileOid(ckfileOid.trim());
            if (!isBlank(engDocOid)) {
                return canEngDoc(engDocOid, Action.DOWNLOAD);
            }
            String docOid = targetMapper.selectDocumentOidByCkfileOid(ckfileOid.trim());
            if (!isBlank(docOid)) {
                return permissionService.can(docOid.trim(), "DOCUMENT", Action.DOWNLOAD);
            }
            return true;
        } catch (Exception e) {
            log.warn("文件归属权限判定失败（按允许处理）: ckfile={}, err={}",
                    ckfileOid, e.getMessage());
            return true;
        }
    }

    private boolean canByResolved(java.util.function.Function<String, String> resolver,
                                  String oid, Action action, String kind) {
        if (isBlank(oid) || action == null) {
            return false;
        }
        String engDocOid;
        try {
            engDocOid = resolver.apply(oid.trim());
        } catch (Exception e) {
            log.warn("反查工程数据主对象失败（按无权限处理）: kind={}, oid={}, err={}",
                    kind, oid, e.getMessage());
            return false;
        }
        if (isBlank(engDocOid)) {
            return isAdminBypass();
        }
        return canEngDoc(engDocOid, action);
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
