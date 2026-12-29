/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.controller;

import cn.ck.plm.base.service.api.CapabilityService;
import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.base.util.UserContext;
import cn.ck.plm.iam.dto.ApiResponse;
import cn.ck.plm.iam.entity.Role;
import cn.ck.plm.iam.mapper.RoleMapper;
import cn.ck.plm.permission.dto.ContainerGrantVO;
import cn.ck.plm.permission.dto.ContainerNode;
import cn.ck.plm.permission.entity.ContainerGrant;
import cn.ck.plm.permission.mapper.ContainerGrantMapper;
import cn.ck.plm.permission.mapper.ContainerMetaMapper;
import cn.ck.plm.permission.model.Action;
import cn.ck.plm.permission.model.Profile;
import cn.ck.plm.permission.model.RoleProfileMapping;
import cn.ck.plm.permission.service.api.PermissionService;
import cn.ck.plm.product.entity.TeamMember;
import cn.ck.plm.product.mapper.TeamMemberMapper;
import cn.ck.plm.softtype.entity.TypeDefinition;
import cn.ck.plm.softtype.mapper.TypeDefinitionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 容器授权管理接口 —— 「容器 × 角色」授权的查询 / 新增 / 移除，以及租户级灰度开关。
 *
 * <p>授权按角色生效，不针对具体用户：
 * <ul>
 *   <li>可授权角色 = 该容器关联团队（{@code ck_team_member}）中已加入的角色；
 *       未进入容器团队的角色不可添加授权；</li>
 *   <li>授权写入后，任意用户只要拥有匹配的角色（全局角色或团队角色）即获得对应档位权限。</li>
 * </ul>
 *
 * <p>权限：租户管理员 / 平台管理员可管理任意容器；容器管理员（在目标容器上有效档位 = ADMIN，
 * 例如该系列的产品经理）可管理自己容器的授权。普通用户不可访问。
 *
 * <p>「谁能看/改/删」的判定仍统一走 {@link PermissionService}；本控制器只维护授权数据与开关。
 */
@RestController
@RequestMapping("/api/container-grants")
public class ContainerGrantController {

    private static final Logger log = LoggerFactory.getLogger(ContainerGrantController.class);

    private final ContainerGrantMapper grantMapper;
    private final ContainerMetaMapper containerMetaMapper;
    private final RoleMapper roleMapper;
    private final TeamMemberMapper teamMemberMapper;
    private final TypeDefinitionMapper typeDefinitionMapper;
    private final PermissionService permissionService;
    private final CapabilityService capabilityService;

    public ContainerGrantController(ContainerGrantMapper grantMapper,
                                    ContainerMetaMapper containerMetaMapper,
                                    RoleMapper roleMapper,
                                    TeamMemberMapper teamMemberMapper,
                                    TypeDefinitionMapper typeDefinitionMapper,
                                    PermissionService permissionService,
                                    CapabilityService capabilityService) {
        this.grantMapper = grantMapper;
        this.containerMetaMapper = containerMetaMapper;
        this.roleMapper = roleMapper;
        this.teamMemberMapper = teamMemberMapper;
        this.typeDefinitionMapper = typeDefinitionMapper;
        this.permissionService = permissionService;
        this.capabilityService = capabilityService;
    }

    // ==================== 授权列表 / 维护 ====================

    /** 查询某容器上的全部授权（含角色名 / 档位） */
    @GetMapping
    public ApiResponse<List<ContainerGrantVO>> list(@RequestParam String containerOid) {
        if (isBlank(containerOid)) {
            return ApiResponse.fail(400, "containerOid 不能为空");
        }
        if (!canManageContainer(containerOid.trim())) {
            return ApiResponse.fail(403, "仅容器管理员或租户管理员可查看容器授权");
        }
        String tenantOid = TenantContext.get();
        List<ContainerGrant> grants = grantMapper.selectByContainer(tenantOid, containerOid.trim());
        List<ContainerGrantVO> result = new ArrayList<>();
        Map<String, String> roleNames = roleNameMap();
        Map<String, String> typeNames = typeNameMap();
        if (grants != null) {
            for (ContainerGrant grant : grants) {
                result.add(toVO(grant, roleNames, typeNames));
            }
        }
        return ApiResponse.ok(result);
    }

    /**
     * 查询某容器团队中已加入的角色（可添加授权的角色候选）。
     * 未进入容器团队的角色不会返回，也不可被授权。
     */
    @GetMapping("/available-roles")
    public ApiResponse<List<Map<String, Object>>> availableRoles(@RequestParam String containerOid) {
        if (isBlank(containerOid)) {
            return ApiResponse.fail(400, "containerOid 不能为空");
        }
        String oid = containerOid.trim();
        if (!canManageContainer(oid)) {
            return ApiResponse.fail(403, "仅容器管理员或租户管理员可查看可授权角色");
        }
        String tenantOid = TenantContext.get();
        ContainerNode container = findContainer(oid, tenantOid);
        if (container == null) {
            return ApiResponse.fail(400, "容器不存在: " + oid);
        }
        Map<String, String> roleNames = roleNameMap();
        List<Map<String, Object>> result = new ArrayList<>();
        for (RoleCandidate candidate : containerTeamRoles(container).values()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("roleCode", candidate.roleCode);
            item.put("roleName", isBlank(candidate.roleName) ? roleNames.get(candidate.roleCode) : candidate.roleName);
            item.put("profile", resolveProfile(candidate.roleCode).name());
            item.put("memberCount", candidate.memberCount);
            result.add(item);
        }
        return ApiResponse.ok(result);
    }

    /**
     * 新增容器授权：
     * {@code { containerOid, containerType(可选), roleCode, objectTypeCodes: [模型定义树节点编码...], profile }}
     * 或兼容单对象 {@code { ..., objectTypeCode }}。
     * {@code objectTypeCodes} 包含 {@code "*"} 表示「全部对象类型」（落库 {@code object_type_code=''}，不限对象类型）。
     * 传列表时批量创建，每个对象类型各落一条；只传单个 {@code objectTypeCode} 时返回单条 VO（兼容旧调用）。
     */
    @PostMapping
    public ApiResponse<?> create(@RequestBody Map<String, Object> body) {
        String containerOid = trim(str(body, "containerOid"));
        String roleCode = trim(str(body, "roleCode"));
        String profileCode = trim(str(body, "profile"));
        String bodyType = trim(str(body, "containerType"));
        boolean batch = body != null && body.get("objectTypeCodes") instanceof List;

        // 解析授权对象：'*' = 全部对象类型（空串存储）；否则为模型定义树节点编码（支持多选）
        boolean allObjects = false;
        Set<String> requestedCodes = new LinkedHashSet<>();
        if (batch) {
            for (Object item : (List<?>) body.get("objectTypeCodes")) {
                String code = trim(item == null ? null : String.valueOf(item));
                if (isBlank(code)) {
                    continue;
                }
                if ("*".equals(code)) {
                    allObjects = true;
                } else {
                    requestedCodes.add(code);
                }
            }
        } else {
            String single = trim(str(body, "objectTypeCode"));
            if ("*".equals(single)) {
                allObjects = true;
            } else if (!isBlank(single)) {
                requestedCodes.add(single);
            }
        }
        if (isBlank(containerOid) || isBlank(roleCode)) {
            return ApiResponse.fail(400, "容器、角色不能为空");
        }
        if (!allObjects && requestedCodes.isEmpty()) {
            return ApiResponse.fail(400, "请选择授权对象（模型定义树节点）");
        }
        if (!canManageContainer(containerOid)) {
            return ApiResponse.fail(403, "仅容器管理员或租户管理员可新增容器授权");
        }
        String tenantOid = TenantContext.get();
        ContainerNode container = findContainer(containerOid, tenantOid);
        if (container == null) {
            return ApiResponse.fail(400, "容器不存在: " + containerOid);
        }
        if (!isBlank(bodyType) && !bodyType.equalsIgnoreCase(container.getContainerType())) {
            return ApiResponse.fail(400, "容器类型不匹配: 期望 " + container.getContainerType());
        }
        Role role = roleMapper.selectByCode(roleCode);
        if (role == null) {
            return ApiResponse.fail(400, "角色不存在: " + roleCode);
        }
        // 只能授权容器团队已加入的角色（未进入团队的角色不授权）
        if (!containerTeamRoles(container).containsKey(roleCode)) {
            return ApiResponse.fail(400, "角色「" + (role.getName() != null ? role.getName() : roleCode)
                    + "」未加入该容器团队，无法添加授权");
        }
        // 权限集由管理员选择；未传时按角色静态映射兜底
        Profile selectedProfile;
        if (isBlank(profileCode)) {
            selectedProfile = resolveProfile(roleCode);
        } else {
            selectedProfile = Profile.fromCode(profileCode);
            if (selectedProfile == null) {
                return ApiResponse.fail(400, "权限集不合法: " + profileCode
                        + "（可选 ADMIN / CONTRIBUTOR / REVIEWER / VIEWER）");
            }
        }
        // 授权对象必须存在（来自模型定义树）；'*' = 全部对象类型（空串）
        Set<String> canonicalCodes = new LinkedHashSet<>();
        if (allObjects) {
            canonicalCodes.add("");
        } else {
            for (String code : requestedCodes) {
                TypeDefinition objectType = typeDefinitionMapper.selectByCode(code, tenantOid, tenantOid);
                if (objectType == null) {
                    return ApiResponse.fail(400, "授权对象不存在: " + code);
                }
                canonicalCodes.add(isBlank(objectType.getCode()) ? code : objectType.getCode().trim());
            }
        }
        // 先校验重复，再统一落库
        for (String canonical : canonicalCodes) {
            ContainerGrant existing = grantMapper.selectByUnique(tenantOid, containerOid, roleCode, canonical);
            if (existing != null) {
                return ApiResponse.fail(400, "该容器已拥有此角色在该对象上的授权");
            }
        }
        Map<String, String> roleNames = roleNameMap();
        Map<String, String> typeNames = typeNameMap();
        List<ContainerGrant> created = new ArrayList<>();
        for (String canonical : canonicalCodes) {
            ContainerGrant grant = new ContainerGrant();
            grant.setContainerOid(containerOid);
            grant.setContainerType(container.getContainerType());
            grant.setRoleCode(roleCode);
            grant.setObjectTypeCode(canonical);
            grant.setProfile(selectedProfile.name());
            grant.setTenantOid(tenantOid);
            grant.setCreator(UserContext.get());
            grant.setCreatedAt(LocalDateTime.now());
            try {
                grantMapper.insert(grant);
                created.add(grant);
            } catch (org.springframework.dao.DuplicateKeyException e) {
                rollbackCreated(tenantOid, created);
                return ApiResponse.fail(400, "该容器已拥有此角色授权");
            } catch (Exception e) {
                rollbackCreated(tenantOid, created);
                log.error("新增容器授权失败: container={}, role={}, objectType={}",
                        containerOid, roleCode, canonical, e);
                return ApiResponse.fail(500, "新增容器授权失败: " + e.getMessage());
            }
        }
        List<ContainerGrantVO> vos = new ArrayList<>();
        for (ContainerGrant grant : created) {
            vos.add(toVO(grant, roleNames, typeNames));
        }
        if (batch) {
            return ApiResponse.ok(vos);
        }
        return ApiResponse.ok(vos.isEmpty() ? null : vos.get(0));
    }

    private void rollbackCreated(String tenantOid, List<ContainerGrant> created) {
        for (ContainerGrant grant : created) {
            try {
                grantMapper.deleteByOid(tenantOid, grant.getOid());
            } catch (Exception e) {
                log.warn("回滚已创建授权失败: oid={}, err={}", grant.getOid(), e.getMessage());
            }
        }
    }

    /** 移除一条容器授权 */
    @DeleteMapping("/{oid}")
    public ApiResponse<Void> delete(@PathVariable String oid) {
        String tenantOid = TenantContext.get();
        ContainerGrant grant = grantMapper.selectByOid(tenantOid, oid);
        if (grant == null) {
            return ApiResponse.fail(404, "授权不存在");
        }
        if (!canManageContainer(grant.getContainerOid())) {
            return ApiResponse.fail(403, "仅容器管理员或租户管理员可移除容器授权");
        }
        grantMapper.deleteByOid(tenantOid, oid);
        return ApiResponse.ok();
    }

    /**
     * 当前用户在某容器 + 模型对象类型上的允许动作（登录即可调用，供前端菜单 / 按钮显隐）。
     * 开关关闭 / 管理员 / 系统身份返回全部动作；无授权返回空数组。
     */
    @GetMapping("/my-access")
    public ApiResponse<Map<String, Object>> myAccess(@RequestParam String containerOid,
                                                     @RequestParam(required = false) String objectTypeCode) {
        if (isBlank(containerOid)) {
            return ApiResponse.fail(400, "containerOid 不能为空");
        }
        Set<Action> allowed = permissionService.allowedActions(containerOid.trim(), trim(objectTypeCode));
        List<String> actions = new ArrayList<>();
        for (Action action : Action.values()) {
            if (allowed != null && allowed.contains(action)) {
                actions.add(action.name());
            }
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("containerOid", containerOid.trim());
        data.put("objectTypeCode", trim(objectTypeCode));
        data.put("actions", actions);
        return ApiResponse.ok(data);
    }

    // ==================== 租户级灰度开关 ====================

    /** 读取容器权限开关状态（仅租户管理员） */
    @GetMapping("/settings")
    public ApiResponse<Map<String, Object>> settings() {
        if (!permissionService.isSystemPrincipal() && !permissionService.isAdmin()) {
            return ApiResponse.fail(403, "仅租户管理员可查看权限开关");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("capabilityCode", PermissionService.CAPABILITY_CODE);
        data.put("enabled", capabilityService.has(PermissionService.CAPABILITY_CODE));
        return ApiResponse.ok(data);
    }

    /** 开启 / 关闭容器权限模式（仅租户管理员） */
    @PutMapping("/settings")
    public ApiResponse<Map<String, Object>> updateSettings(@RequestBody Map<String, Object> body) {
        if (!permissionService.isSystemPrincipal() && !permissionService.isAdmin()) {
            return ApiResponse.fail(403, "仅租户管理员可修改权限开关");
        }
        Object raw = body == null ? null : body.get("enabled");
        if (!(raw instanceof Boolean)) {
            return ApiResponse.fail(400, "enabled 必须为布尔值");
        }
        boolean enabled = (Boolean) raw;
        try {
            capabilityService.setEnabled(PermissionService.CAPABILITY_CODE, enabled);
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(400, e.getMessage());
        } catch (Exception e) {
            log.error("设置容器权限开关失败: enabled={}", enabled, e);
            return ApiResponse.fail(500, "设置开关失败: " + e.getMessage());
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("capabilityCode", PermissionService.CAPABILITY_CODE);
        data.put("enabled", capabilityService.has(PermissionService.CAPABILITY_CODE));
        return ApiResponse.ok(data);
    }

    // ==================== 内部 ====================

    /**
     * 当前用户能否管理该容器的授权：系统 / 租户管理员 / 该容器上有效档位 = ADMIN 的容器管理员。
     * 不依赖灰度开关（开关关闭时也可先预置授权数据）。
     */
    private boolean canManageContainer(String containerOid) {
        if (permissionService.isSystemPrincipal()) {
            return true;
        }
        String userOid = permissionService.currentUserOid();
        if (userOid == null) {
            return false;
        }
        if (permissionService.isAdmin(userOid)) {
            return true;
        }
        return permissionService.effectiveProfile(userOid, containerOid) == Profile.ADMIN;
    }

    private ContainerNode findContainer(String containerOid, String tenantOid) {
        try {
            ContainerNode node = containerMetaMapper.selectProductModelByOid(containerOid);
            if (node != null) {
                return node;
            }
            node = containerMetaMapper.selectProductLineByOid(containerOid);
            if (node != null) {
                return node;
            }
            return containerMetaMapper.selectResourceContainerByOid(containerOid, tenantOid);
        } catch (Exception e) {
            log.warn("查询容器失败: oid={}, err={}", containerOid, e.getMessage());
            return null;
        }
    }

    /**
     * 容器团队已加入的角色：读取容器关联团队（{@code ck_team_member}）成员上的
     * {@code role_name}，按 {@code ck_role} 名称映射为角色码（也兼容直接写角色码）。
     */
    private Map<String, RoleCandidate> containerTeamRoles(ContainerNode container) {
        Map<String, RoleCandidate> result = new LinkedHashMap<>();
        if (container == null || isBlank(container.getTeamOid())) {
            return result;
        }
        List<TeamMember> members;
        try {
            members = teamMemberMapper.selectByTeamOid(container.getTeamOid());
        } catch (Exception e) {
            log.warn("读取容器团队成员失败: teamOid={}, err={}", container.getTeamOid(), e.getMessage());
            return result;
        }
        if (members == null || members.isEmpty()) {
            return result;
        }
        Map<String, String> nameToCode = new HashMap<>();
        Set<String> codes = new HashSet<>();
        Map<String, String> codeToName = new HashMap<>();
        try {
            List<Role> roles = roleMapper.selectAll();
            for (Role role : roles == null ? List.<Role>of() : roles) {
                if (role == null || isBlank(role.getCode())) {
                    continue;
                }
                String code = role.getCode().trim();
                codes.add(code);
                if (!isBlank(role.getName())) {
                    nameToCode.putIfAbsent(role.getName().trim(), code);
                    codeToName.putIfAbsent(code, role.getName().trim());
                }
            }
        } catch (Exception e) {
            log.warn("读取角色字典失败: {}", e.getMessage());
        }
        Set<String> seenRoleNames = new LinkedHashSet<>();
        for (TeamMember member : members) {
            if (member == null) {
                continue;
            }
            String roleName = member.getRoleName() == null ? "" : member.getRoleName().trim();
            if (roleName.isEmpty()) {
                continue;
            }
            seenRoleNames.add(roleName);
        }
        for (String roleName : seenRoleNames) {
            String code = nameToCode.get(roleName);
            if (isBlank(code)) {
                String upper = roleName.toUpperCase();
                if (codes.contains(upper)) {
                    code = upper;
                }
            }
            if (isBlank(code)) {
                continue;
            }
            RoleCandidate candidate = result.computeIfAbsent(code, k -> {
                RoleCandidate c = new RoleCandidate();
                c.roleCode = k;
                c.roleName = codeToName.getOrDefault(k, roleName);
                return c;
            });
            for (TeamMember member : members) {
                if (member != null && roleName.equals(member.getRoleName() == null ? null : member.getRoleName().trim())) {
                    candidate.memberCount++;
                }
            }
        }
        return result;
    }

    private static final class RoleCandidate {
        String roleCode;
        String roleName;
        int memberCount;
    }

    private Profile resolveProfile(String roleCode) {
        if (isBlank(roleCode)) {
            return Profile.VIEWER;
        }
        String code = roleCode.trim();
        if (RoleProfileMapping.isAdminRole(code)) {
            return Profile.ADMIN;
        }
        return RoleProfileMapping.profileOf(code);
    }

    private Map<String, String> roleNameMap() {
        Map<String, String> map = new HashMap<>();
        try {
            List<Role> roles = roleMapper.selectAll();
            for (Role role : roles == null ? List.<Role>of() : roles) {
                if (role != null && !isBlank(role.getCode())) {
                    map.putIfAbsent(role.getCode(), role.getName());
                }
            }
        } catch (Exception e) {
            log.warn("读取角色名称失败: {}", e.getMessage());
        }
        return map;
    }

    private Map<String, String> typeNameMap() {
        Map<String, String> map = new HashMap<>();
        try {
            String tenantOid = TenantContext.get();
            List<TypeDefinition> types = typeDefinitionMapper.selectAll(tenantOid, tenantOid);
            for (TypeDefinition td : types == null ? List.<TypeDefinition>of() : types) {
                if (td != null && !isBlank(td.getCode())) {
                    map.putIfAbsent(td.getCode().trim(), td.getName());
                }
            }
        } catch (Exception e) {
            log.warn("读取类型定义名称失败: {}", e.getMessage());
        }
        return map;
    }

    private ContainerGrantVO toVO(ContainerGrant grant, Map<String, String> roleNames,
                                  Map<String, String> typeNames) {
        ContainerGrantVO vo = new ContainerGrantVO();
        vo.setOid(grant.getOid());
        vo.setContainerOid(grant.getContainerOid());
        vo.setContainerType(grant.getContainerType());
        vo.setRoleCode(grant.getRoleCode());
        vo.setRoleName(roleNames.get(grant.getRoleCode()));
        vo.setObjectTypeCode(grant.getObjectTypeCode());
        String objectTypeCode = grant.getObjectTypeCode();
        if (!isBlank(objectTypeCode)) {
            vo.setObjectTypeName(typeNames.getOrDefault(objectTypeCode.trim(), objectTypeCode.trim()));
        }
        Profile stored = Profile.fromCode(grant.getProfile());
        vo.setProfile((stored != null ? stored : resolveProfile(grant.getRoleCode())).name());
        vo.setCreator(grant.getCreator());
        vo.setCreatedAt(grant.getCreatedAt());
        return vo;
    }

    private static String str(Map<String, Object> body, String key) {
        if (body == null) {
            return null;
        }
        Object value = body.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private static String trim(String s) {
        return s == null ? null : s.trim();
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
