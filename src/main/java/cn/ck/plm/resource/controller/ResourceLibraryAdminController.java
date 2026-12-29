/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.resource.controller;

import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.base.util.UserContext;
import cn.ck.plm.iam.dto.ApiResponse;
import cn.ck.plm.iam.entity.User;
import cn.ck.plm.iam.mapper.UserMapper;
import cn.ck.plm.permission.service.api.PermissionService;
import cn.ck.plm.resource.entity.ResourceContainer;
import cn.ck.plm.resource.entity.ResourceLibraryAdmin;
import cn.ck.plm.resource.mapper.ResourceContainerMapper;
import cn.ck.plm.resource.mapper.ResourceLibraryAdminMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 企业资源库管理员清单 REST 控制器（业务配置中心 → 资源库配置 → 资源库管理员）。
 *
 * <p>按「资源库（资源子库容器）」维护管理员用户清单，清单内用户对该资源库容器具备
 * ADMIN 档位（等同租户管理员操作该资源库内容的权限，见 {@code PermissionServiceImpl}）。
 * 清单的查询与维护仅限租户管理员 / 平台管理员。
 */
@RestController
@RequestMapping("/api/resource-library-admins")
public class ResourceLibraryAdminController {

    private static final Logger log = LoggerFactory.getLogger(ResourceLibraryAdminController.class);

    private final ResourceLibraryAdminMapper adminMapper;
    private final ResourceContainerMapper containerMapper;
    private final UserMapper userMapper;
    private final PermissionService permissionService;

    public ResourceLibraryAdminController(ResourceLibraryAdminMapper adminMapper,
                                          ResourceContainerMapper containerMapper,
                                          UserMapper userMapper,
                                          PermissionService permissionService) {
        this.adminMapper = adminMapper;
        this.containerMapper = containerMapper;
        this.userMapper = userMapper;
        this.permissionService = permissionService;
    }

    /** 查询本租户各资源库及其管理员清单 */
    @GetMapping
    public ApiResponse<List<Map<String, Object>>> list() {
        if (!isTenantAdmin()) {
            return ApiResponse.fail(403, "仅租户管理员可查看资源库管理员清单");
        }
        String tenantOid = TenantContext.get();
        List<ResourceContainer> libraries = resourceLibraries(tenantOid);
        Map<String, String> displayNameByUser = new HashMap<>();
        try {
            List<User> users = userMapper.selectAll(tenantOid);
            for (User u : users == null ? List.<User>of() : users) {
                if (u != null && u.getUsername() != null) {
                    String dn = (u.getDisplayName() == null || u.getDisplayName().trim().isEmpty())
                            ? u.getUsername() : u.getDisplayName().trim();
                    displayNameByUser.put(u.getUsername().trim(), dn);
                }
            }
        } catch (Exception e) {
            log.warn("读取租户用户清单失败（管理员显示名退回用户名）: tenant={}, err={}", tenantOid, e.getMessage());
        }
        Map<String, List<Map<String, Object>>> adminsByContainer = new HashMap<>();
        try {
            List<ResourceLibraryAdmin> rows = adminMapper.selectByTenant(tenantOid);
            for (ResourceLibraryAdmin row : rows == null ? List.<ResourceLibraryAdmin>of() : rows) {
                if (row == null || row.getContainerOid() == null || row.getUserId() == null) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("userId", row.getUserId());
                item.put("displayName", displayNameByUser.getOrDefault(row.getUserId(), row.getUserId()));
                adminsByContainer
                        .computeIfAbsent(row.getContainerOid().trim(), k -> new ArrayList<>())
                        .add(item);
            }
        } catch (Exception e) {
            log.warn("读取资源库管理员清单失败（按空清单处理）: tenant={}, err={}", tenantOid, e.getMessage());
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (ResourceContainer lib : libraries) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("containerOid", lib.getOid());
            item.put("code", lib.getCode());
            item.put("name", lib.getName());
            item.put("admins", adminsByContainer.getOrDefault(lib.getOid(), new ArrayList<>()));
            result.add(item);
        }
        return ApiResponse.ok(result);
    }

    /** 向某资源库管理员清单添加用户（body: { containerOid, userId }） */
    @PostMapping
    public ApiResponse<Void> add(@RequestBody Map<String, Object> body) {
        if (!isTenantAdmin()) {
            return ApiResponse.fail(403, "仅租户管理员可维护资源库管理员清单");
        }
        String containerOid = trim(body == null ? null : body.get("containerOid"));
        String userId = trim(body == null ? null : body.get("userId"));
        if (containerOid.isEmpty() || userId.isEmpty()) {
            return ApiResponse.fail(400, "containerOid 与 userId 不能为空");
        }
        String tenantOid = TenantContext.get();
        if (findLibrary(tenantOid, containerOid) == null) {
            return ApiResponse.fail(400, "资源库不存在: " + containerOid);
        }
        boolean userExists = false;
        try {
            List<User> users = userMapper.selectAll(tenantOid);
            for (User u : users == null ? List.<User>of() : users) {
                if (u != null && u.getUsername() != null && userId.equals(u.getUsername().trim())) {
                    userExists = true;
                    break;
                }
            }
        } catch (Exception e) {
            log.warn("校验资源库管理员用户失败: tenant={}, user={}, err={}", tenantOid, userId, e.getMessage());
        }
        if (!userExists) {
            return ApiResponse.fail(400, "用户不存在: " + userId);
        }
        ResourceLibraryAdmin admin = new ResourceLibraryAdmin();
        admin.setOid(UUID.randomUUID().toString());
        admin.setTenantOid(tenantOid);
        admin.setContainerOid(containerOid);
        admin.setUserId(userId);
        admin.setCreator(UserContext.get());
        admin.setCreatedAt(LocalDateTime.now());
        try {
            adminMapper.insert(admin);
            return ApiResponse.ok();
        } catch (Exception e) {
            log.error("添加资源库管理员失败: tenant={}, container={}, user={}", tenantOid, containerOid, userId, e);
            return ApiResponse.fail(500, "添加资源库管理员失败: " + e.getMessage());
        }
    }

    /** 从某资源库管理员清单移除用户 */
    @DeleteMapping
    public ApiResponse<Void> remove(@RequestParam String containerOid, @RequestParam String userId) {
        if (!isTenantAdmin()) {
            return ApiResponse.fail(403, "仅租户管理员可维护资源库管理员清单");
        }
        String cid = trim(containerOid);
        String uid = trim(userId);
        if (cid.isEmpty() || uid.isEmpty()) {
            return ApiResponse.fail(400, "containerOid 与 userId 不能为空");
        }
        try {
            adminMapper.delete(TenantContext.get(), cid, uid);
            return ApiResponse.ok();
        } catch (Exception e) {
            log.error("移除资源库管理员失败: container={}, user={}", cid, uid, e);
            return ApiResponse.fail(500, "移除资源库管理员失败: " + e.getMessage());
        }
    }

    // ==================== 内部 ====================

    private boolean isTenantAdmin() {
        return permissionService.isSystemPrincipal() || permissionService.isAdmin();
    }

    private List<ResourceContainer> resourceLibraries(String tenantOid) {
        ResourceContainer root = containerMapper.selectRoot(tenantOid);
        if (root == null) {
            return List.of();
        }
        List<ResourceContainer> children = containerMapper.selectChildren(root.getOid(), tenantOid);
        return children == null ? List.of() : children;
    }

    private ResourceContainer findLibrary(String tenantOid, String containerOid) {
        for (ResourceContainer lib : resourceLibraries(tenantOid)) {
            if (lib != null && containerOid.equals(trim(lib.getOid()))) {
                return lib;
            }
        }
        return null;
    }

    private static String trim(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }
}
