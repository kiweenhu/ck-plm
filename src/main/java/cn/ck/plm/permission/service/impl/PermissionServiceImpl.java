/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.service.impl;

import cn.ck.plm.base.service.api.CapabilityService;
import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.base.util.UserContext;
import cn.ck.plm.iam.entity.Role;
import cn.ck.plm.iam.entity.User;
import cn.ck.plm.iam.mapper.RoleMapper;
import cn.ck.plm.iam.mapper.UserMapper;
import cn.ck.plm.iam.service.api.UserService;
import cn.ck.plm.permission.dto.ContainerNode;
import cn.ck.plm.permission.dto.ObjectContainerRef;
import cn.ck.plm.permission.entity.ContainerGrant;
import cn.ck.plm.permission.mapper.ContainerGrantMapper;
import cn.ck.plm.permission.mapper.ContainerMetaMapper;
import cn.ck.plm.permission.mapper.PermissionTargetMapper;
import cn.ck.plm.permission.model.Action;
import cn.ck.plm.permission.model.Profile;
import cn.ck.plm.permission.model.RoleProfileMapping;
import cn.ck.plm.permission.service.api.PermissionService;
import cn.ck.plm.product.entity.TeamMember;
import cn.ck.plm.product.mapper.TeamMemberMapper;
import cn.ck.plm.resource.mapper.ResourceLibraryAdminMapper;
import cn.ck.plm.softtype.entity.TypeDefinition;
import cn.ck.plm.softtype.mapper.TypeDefinitionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * {@link PermissionService} 的实现 —— 容器 × 角色 → 预设档位的统一判定。
 */
@Service
public class PermissionServiceImpl implements PermissionService {

    private static final Logger log = LoggerFactory.getLogger(PermissionServiceImpl.class);

    private static final Set<String> CONTAINER_TYPES =
            Set.of("PRODUCT_LINE", "PRODUCT_MODEL", "CORP_RESOURCE");

    /** 明确由容器权限托管的对象宿主（其余宿主暂不纳入，保持既有行为） */
    private static final Set<String> COVERED_OBJECT_TYPES =
            Set.of("PART", "DOCUMENT", "ENG_DOCUMENT", "ENGINEERING_DOCUMENT", "ECAD_SCHEMATIC");

    private final ContainerGrantMapper grantMapper;
    private final ContainerMetaMapper containerMetaMapper;
    private final PermissionTargetMapper targetMapper;
    private final UserMapper userMapper;
    private final UserService userService;
    private final RoleMapper roleMapper;
    private final TeamMemberMapper teamMemberMapper;
    private final TypeDefinitionMapper typeDefinitionMapper;
    private final CapabilityService capabilityService;
    private final ResourceLibraryAdminMapper resourceLibraryAdminMapper;

    public PermissionServiceImpl(ContainerGrantMapper grantMapper,
                                 ContainerMetaMapper containerMetaMapper,
                                 PermissionTargetMapper targetMapper,
                                 UserMapper userMapper,
                                 UserService userService,
                                 RoleMapper roleMapper,
                                 TeamMemberMapper teamMemberMapper,
                                 TypeDefinitionMapper typeDefinitionMapper,
                                 CapabilityService capabilityService,
                                 ResourceLibraryAdminMapper resourceLibraryAdminMapper) {
        this.grantMapper = grantMapper;
        this.containerMetaMapper = containerMetaMapper;
        this.targetMapper = targetMapper;
        this.userMapper = userMapper;
        this.userService = userService;
        this.roleMapper = roleMapper;
        this.teamMemberMapper = teamMemberMapper;
        this.typeDefinitionMapper = typeDefinitionMapper;
        this.capabilityService = capabilityService;
        this.resourceLibraryAdminMapper = resourceLibraryAdminMapper;
    }

    // ==================== 核心接口 ====================

    @Override
    public boolean can(String userOid, String objectOid, String objectType, Action action) {
        if (isBlank(userOid) || isBlank(objectOid) || action == null) {
            return false;
        }
        User user = findUser(userOid);
        if (user == null) {
            return false;
        }
        if (isSystemUser(user) || isAdminUser(user)) {
            return true;
        }
        if (!isContainerPermissionEnabled()) {
            // 灰度开关关闭：保持原有行为（同租户业务对象可写，不新增拦截）
            return true;
        }
        String type = normalizeType(objectType);
        if (CONTAINER_TYPES.contains(type)) {
            return canOnContainerStrict(user, objectOid, action, null);
        }
        ObjectContainerRef ref = resolveObjectContainer(objectOid, type);
        if (ref == null) {
            if (COVERED_OBJECT_TYPES.contains(type)) {
                // 托管对象不存在：不放行（让 Controller 返回 404，或按默认拒绝处理）
                return false;
            }
            // 不在托管范围的对象宿主（变更单、功能架构等）：保持既有行为
            return true;
        }
        if (isBlank(ref.getContainerOid())) {
            // 托管对象没有归属容器：默认拒绝（仅管理员可操作）
            return false;
        }
        String objectTypeCode = isBlank(ref.getObjectTypeCode()) ? type : ref.getObjectTypeCode();
        return canOnContainerStrict(user, ref.getContainerOid(), action, objectTypeCode);
    }

    @Override
    public boolean canOnContainer(String userOid, String containerOid, Action action) {
        return canOnContainer(userOid, containerOid, null, action);
    }

    @Override
    public boolean canOnContainer(String userOid, String containerOid, String objectTypeCode, Action action) {
        if (isBlank(userOid) || isBlank(containerOid) || action == null) {
            return false;
        }
        User user = findUser(userOid);
        if (user == null) {
            return false;
        }
        if (isSystemUser(user) || isAdminUser(user)) {
            return true;
        }
        if (!isContainerPermissionEnabled()) {
            return true;
        }
        return canOnContainerStrict(user, containerOid, action, objectTypeCode);
    }

    @Override
    public Set<String> visibleContainerOids(String userOid, Action action) {
        if (isBlank(userOid) || action == null) {
            return Set.of();
        }
        User user = findUser(userOid);
        if (user == null) {
            return Set.of();
        }
        if (isSystemUser(user) || isAdminUser(user)) {
            return null;
        }
        String tenantOid = resolveTenantOid(user);
        List<ContainerNode> nodes = loadNodes(tenantOid);
        Map<String, ContainerNode> byOid = indexNodes(nodes);
        if (!isContainerPermissionEnabled()) {
            return legacyVisibleOids(user, nodes, byOid);
        }
        UserPermData data = loadUserPermData(user, tenantOid, loadRoleDict(), byOid);
        Set<String> visible = new LinkedHashSet<>();
        TypeHierarchy hierarchy = new TypeHierarchy();
        for (ContainerNode node : nodes) {
            Profile eff = effectiveAlongChain(node, byOid, data, null, hierarchy);
            if (eff != null && eff.allows(action)) {
                visible.add(node.getOid());
            }
        }
        return visible;
    }

    // ==================== 当前登录用户便捷方法 ====================

    @Override
    public boolean can(String objectOid, String objectType, Action action) {
        if (isSystemPrincipal()) {
            return true;
        }
        String uid = currentUserOid();
        return uid != null && can(uid, objectOid, objectType, action);
    }

    @Override
    public boolean canOnContainer(String containerOid, Action action) {
        if (isSystemPrincipal()) {
            return true;
        }
        String uid = currentUserOid();
        return uid != null && canOnContainer(uid, containerOid, action);
    }

    @Override
    public boolean canOnContainerType(String containerOid, String objectTypeCode, Action action) {
        if (isSystemPrincipal()) {
            return true;
        }
        String uid = currentUserOid();
        return uid != null && canOnContainer(uid, containerOid, objectTypeCode, action);
    }

    @Override
    public Set<Action> allowedActions(String containerOid, String objectTypeCode) {
        EnumSet<Action> all = EnumSet.allOf(Action.class);
        if (isSystemPrincipal()) {
            return all;
        }
        String uid = currentUserOid();
        if (uid == null) {
            return EnumSet.noneOf(Action.class);
        }
        User user = findUser(uid);
        if (user == null) {
            return EnumSet.noneOf(Action.class);
        }
        if (isSystemUser(user) || isAdminUser(user) || !isContainerPermissionEnabled()) {
            return all;
        }
        if (isBlank(containerOid)) {
            return EnumSet.noneOf(Action.class);
        }
        String tenantOid = resolveTenantOid(user);
        List<ContainerNode> nodes = loadNodes(tenantOid);
        Map<String, ContainerNode> byOid = indexNodes(nodes);
        ContainerNode node = byOid.get(containerOid.trim());
        if (node == null) {
            return EnumSet.noneOf(Action.class);
        }
        UserPermData data = loadUserPermData(user, tenantOid, loadRoleDict(), byOid);
        Profile eff = effectiveAlongChain(node, byOid, data, objectTypeCode, new TypeHierarchy());
        EnumSet<Action> result = EnumSet.noneOf(Action.class);
        if (eff != null) {
            for (Action a : Action.values()) {
                if (eff.allows(a)) {
                    result.add(a);
                }
            }
        }
        return result;
    }

    @Override
    public BiPredicate<String, String> containerObjectAccess(Action action) {
        if (action == null) {
            return (containerOid, objectTypeCode) -> false;
        }
        if (isSystemPrincipal()) {
            return (containerOid, objectTypeCode) -> true;
        }
        String uid = currentUserOid();
        if (uid == null) {
            return (containerOid, objectTypeCode) -> false;
        }
        User user = findUser(uid);
        if (user == null) {
            return (containerOid, objectTypeCode) -> false;
        }
        if (isSystemUser(user) || isAdminUser(user) || !isContainerPermissionEnabled()) {
            return (containerOid, objectTypeCode) -> true;
        }
        String tenantOid = resolveTenantOid(user);
        List<ContainerNode> nodes = loadNodes(tenantOid);
        Map<String, ContainerNode> byOid = indexNodes(nodes);
        UserPermData data = loadUserPermData(user, tenantOid, loadRoleDict(), byOid);
        TypeHierarchy hierarchy = new TypeHierarchy();
        return (containerOid, objectTypeCode) -> {
            if (isBlank(containerOid)) {
                return false;
            }
            ContainerNode node = byOid.get(containerOid.trim());
            if (node == null) {
                return false;
            }
            Profile eff = effectiveAlongChain(node, byOid, data, objectTypeCode, hierarchy);
            return eff != null && eff.allows(action);
        };
    }

    @Override
    public Set<String> visibleContainerOids(Action action) {
        if (isSystemPrincipal()) {
            return null;
        }
        String uid = currentUserOid();
        if (uid == null) {
            return Set.of();
        }
        return visibleContainerOids(uid, action);
    }

    @Override
    public boolean isAdmin() {
        String uid = currentUserOid();
        if (uid == null) {
            return false;
        }
        User user = findUser(uid);
        return user != null && isAdminUser(user);
    }

    @Override
    public boolean isAdmin(String userOid) {
        User user = findUser(userOid);
        return user != null && isAdminUser(user);
    }

    @Override
    public boolean isContainerPermissionEnabled() {
        try {
            return capabilityService.has(CAPABILITY_CODE);
        } catch (Exception e) {
            log.warn("读取租户能力开关 {} 失败（按关闭处理）: {}", CAPABILITY_CODE, e.getMessage());
            return false;
        }
    }

    @Override
    public boolean isSystemPrincipal() {
        String username = currentUsername();
        return username != null && "system".equalsIgnoreCase(username);
    }

    // ==================== 辅助查询 ====================

    @Override
    public Profile effectiveProfile(String userOid, String containerOid) {
        if (isBlank(userOid) || isBlank(containerOid)) {
            return null;
        }
        User user = findUser(userOid);
        if (user == null) {
            return null;
        }
        if (isSystemUser(user) || isAdminUser(user)) {
            return Profile.ADMIN;
        }
        String tenantOid = resolveTenantOid(user);
        List<ContainerNode> nodes = loadNodes(tenantOid);
        Map<String, ContainerNode> byOid = indexNodes(nodes);
        ContainerNode node = byOid.get(containerOid);
        if (node == null) {
            return null;
        }
        UserPermData data = loadUserPermData(user, tenantOid, loadRoleDict(), byOid);
        return effectiveAlongChain(node, byOid, data, null, new TypeHierarchy());
    }

    @Override
    public Set<String> myRoleCodesUnder(String ownerOid) {
        RoleSets sets = resolveMyRolesUnder(ownerOid);
        return sets.codes;
    }

    @Override
    public Set<String> myRoleNamesUnder(String ownerOid) {
        RoleSets sets = resolveMyRolesUnder(ownerOid);
        return sets.names;
    }

    @Override
    public ObjectContainerRef resolveObjectContainer(String objectOid, String objectType) {
        if (isBlank(objectOid)) {
            return null;
        }
        String type = normalizeType(objectType);
        if (CONTAINER_TYPES.contains(type)) {
            ObjectContainerRef ref = new ObjectContainerRef();
            ref.setContainerOid(objectOid);
            ref.setContainerType(type);
            return ref;
        }
        try {
            switch (type) {
                case "PART":
                    return targetMapper.selectPartContainer(objectOid);
                case "DOCUMENT":
                    return targetMapper.selectDocumentContainer(objectOid);
                case "ENG_DOCUMENT":
                case "ENGINEERING_DOCUMENT":
                    return targetMapper.selectEngDocumentContainer(objectOid);
                case "ECAD_SCHEMATIC":
                    return targetMapper.selectEcadSchematicContainer(objectOid);
                default:
                    break;
            }
            // 类型未知（如软类型编码 / 实体宿主别名）：依次在托管对象表中探查
            ObjectContainerRef ref = targetMapper.selectPartContainer(objectOid);
            if (ref != null) return ref;
            ref = targetMapper.selectDocumentContainer(objectOid);
            if (ref != null) return ref;
            ref = targetMapper.selectEngDocumentContainer(objectOid);
            if (ref != null) return ref;
            ref = targetMapper.selectEcadSchematicContainer(objectOid);
            return ref;
        } catch (Exception e) {
            log.warn("解析对象所属容器失败（按未命中处理）: oid={}, type={}, err={}",
                    objectOid, objectType, e.getMessage());
            return null;
        }
    }

    @Override
    public String currentUserOid() {
        return resolveUserOid(currentUsername());
    }

    @Override
    public String resolveUserOid(String username) {
        if (isBlank(username)) {
            return null;
        }
        try {
            User user = userMapper.selectByUsername(username.trim());
            return user == null ? null : user.getOid();
        } catch (Exception e) {
            log.warn("按用户名解析用户失败: user={}, err={}", username, e.getMessage());
            return null;
        }
    }

    // ==================== 内部：严格模式判定 ====================

    private boolean canOnContainerStrict(User user, String containerOid, Action action, String objectTypeCode) {
        String tenantOid = resolveTenantOid(user);
        List<ContainerNode> nodes = loadNodes(tenantOid);
        Map<String, ContainerNode> byOid = indexNodes(nodes);
        ContainerNode node = byOid.get(containerOid);
        if (node == null) {
            return false;
        }
        UserPermData data = loadUserPermData(user, tenantOid, loadRoleDict(), byOid);
        Profile eff = effectiveAlongChain(node, byOid, data, objectTypeCode, new TypeHierarchy());
        return eff != null && eff.allows(action);
    }

    /**
     * 容器树单向继承：从 node 起沿 parentOid 向上，命中 {@code inherit_disabled} 的容器
     * 不再继续向上；所有命中授权取最大档位（并集，不做拒绝）。
     * objectTypeCode 非空时，只统计授权对象（模型定义树节点）匹配该类型的授权。
     */
    private Profile effectiveAlongChain(ContainerNode node, Map<String, ContainerNode> byOid,
                                        UserPermData data, String objectTypeCode,
                                        TypeHierarchy hierarchy) {
        List<ContainerNode> chain = new ArrayList<>();
        ContainerNode current = node;
        Set<String> seen = new HashSet<>();
        int guard = 0;
        while (current != null && guard++ < 30 && seen.add(current.getOid())) {
            chain.add(current);
            if (current.isInheritDisabled()) {
                break;
            }
            String parentOid = current.getParentOid();
            current = isBlank(parentOid) ? null : byOid.get(parentOid);
        }
        Profile effective = null;
        for (ContainerNode c : chain) {
            effective = Profile.max(effective,
                    directProfile(c, data, objectTypeCode, hierarchy));
        }
        return effective;
    }

    /**
     * 单个容器对当前用户的档位贡献（按用户在容器团队中的角色逐个判定）：
     * 角色在该容器 + 对象类型上配置了显式授权 → 取命中的显式授权最大档位；
     * 未配置（未命中任何显式授权）→ 默认 {@link Profile#VIEWER}（只读，宁严勿松）。
     * 容器未关联团队 / 用户不在该团队 → 系列/型号无贡献；资源库容器（CORP_RESOURCE）沿用旧口径
     * 不做团队可见性限制，默认只读 VIEWER（否则无团队绑定的资源库只有管理员看得到）。
     */
    private Profile directProfile(ContainerNode node, UserPermData data,
                                  String objectTypeCode, TypeHierarchy hierarchy) {
        String teamOid = node.getTeamOid();
        boolean isResource = "CORP_RESOURCE".equals(normalizeType(node.getContainerType()));
        // 资源库管理员清单：清单内用户对该资源库容器具备 ADMIN 档位（等同租户管理员操作该库内容）
        if (isResource && data.resourceAdminContainerOids.contains(node.getOid())) {
            return Profile.ADMIN;
        }
        boolean hasTeamRole = !isBlank(teamOid) && data.memberTeamOids.contains(teamOid);
        if (!hasTeamRole) {
            return isResource ? Profile.VIEWER : null;
        }
        Set<String> myRoles = data.teamRoleCodesByTeam.get(teamOid);
        Profile result = null;
        if (myRoles != null) {
            for (String roleCode : myRoles) {
                if (isBlank(roleCode)) {
                    continue;
                }
                Profile p = matchedGrantProfile(node, roleCode, data, objectTypeCode, hierarchy);
                if (p == null) {
                    p = Profile.VIEWER;
                }
                result = Profile.max(result, p);
            }
        }
        // 团队成员但角色名缺失 / 未映射：同样默认只读
        return result == null ? Profile.VIEWER : result;
    }

    /** 某角色在该容器上命中的显式授权最大档位（按对象类型过滤；未命中返回 null） */
    private Profile matchedGrantProfile(ContainerNode node, String roleCode, UserPermData data,
                                         String objectTypeCode, TypeHierarchy hierarchy) {
        List<GrantSlice> grants = data.grantsByContainer.get(node.getOid());
        if (grants == null) {
            return null;
        }
        Profile result = null;
        for (GrantSlice gs : grants) {
            if (gs == null || gs.profile == null) {
                continue;
            }
            if (!roleCode.equals(gs.roleCode)) {
                continue;
            }
            if (isBlank(objectTypeCode)
                    || matchesGrantType(gs.objectTypeCode, objectTypeCode, hierarchy, data.tenantOid)) {
                result = Profile.max(result, gs.profile);
            }
        }
        return result;
    }

    /**
     * 授权对象匹配：授权行的 object_type_code 为空表示不限对象类型；
     * 否则对象自身的类型编码等于该值，或该值是对象类型的父类型/根类型时视为匹配
     * （例如授权对象选 PART，则 ELECTRONIC / STRUCTURAL / STD_PART 等子类型都命中）。
     */
    private boolean matchesGrantType(String grantTypeCode, String objectTypeCode,
                                     TypeHierarchy hierarchy, String tenantOid) {
        if (isBlank(grantTypeCode) || isBlank(objectTypeCode)) {
            return true;
        }
        String g = grantTypeCode.trim().toUpperCase();
        String t = objectTypeCode.trim().toUpperCase();
        if (g.equals(t)) {
            return true;
        }
        hierarchy.ensureLoaded(tenantOid);
        TypeDefinition td = hierarchy.byCodeUpper.get(t);
        if (td == null) {
            return false;
        }
        if (!isBlank(td.getRootTypeCode()) && g.equals(td.getRootTypeCode().trim().toUpperCase())) {
            return true;
        }
        String parentOid = td.getParentOid();
        Set<String> seen = new HashSet<>();
        while (!isBlank(parentOid) && seen.add(parentOid)) {
            TypeDefinition parent = hierarchy.byOid.get(parentOid);
            if (parent == null) {
                break;
            }
            if (!isBlank(parent.getCode()) && g.equals(parent.getCode().trim().toUpperCase())) {
                return true;
            }
            if (!isBlank(parent.getRootTypeCode())
                    && g.equals(parent.getRootTypeCode().trim().toUpperCase())) {
                return true;
            }
            parentOid = parent.getParentOid();
        }
        return false;
    }

    // ==================== 内部：身份 / 管理员判定 ====================

    private String currentUsername() {
        String username = UserContext.get();
        return isBlank(username) ? null : username.trim();
    }

    private User findUser(String oidOrUsername) {
        if (isBlank(oidOrUsername)) {
            return null;
        }
        String key = oidOrUsername.trim();
        try {
            User user = userMapper.selectByOid(key);
            if (user != null) {
                return user;
            }
            return userMapper.selectByUsername(key);
        } catch (Exception e) {
            log.warn("查找用户失败: {} - {}", key, e.getMessage());
            return null;
        }
    }

    private boolean isSystemUser(User user) {
        return user != null && user.getUsername() != null
                && "system".equalsIgnoreCase(user.getUsername().trim());
    }

    private boolean isAdminUser(User user) {
        if (user == null || isBlank(user.getOid())) {
            return false;
        }
        try {
            List<Role> roles = userService.getUserRoles(user.getOid());
            for (Role role : roles == null ? List.<Role>of() : roles) {
                if (role != null && RoleProfileMapping.isAdminRole(role.getCode())) {
                    return true;
                }
            }
        } catch (Exception e) {
            log.warn("判定管理员角色失败（按非管理员处理）: user={}, err={}",
                    user.getUsername(), e.getMessage());
        }
        return false;
    }

    // ==================== 内部：角色字典 / 用户授权数据 ====================

    private RoleDict loadRoleDict() {
        RoleDict dict = new RoleDict();
        try {
            List<Role> roles = roleMapper.selectAll();
            for (Role role : roles == null ? List.<Role>of() : roles) {
                if (role == null || isBlank(role.getCode()) || isBlank(role.getName())) {
                    continue;
                }
                String code = role.getCode().trim();
                String name = role.getName().trim();
                dict.nameToCode.putIfAbsent(name, code);
                dict.codeToName.putIfAbsent(code, name);
                dict.codes.add(code);
            }
        } catch (Exception e) {
            log.warn("读取角色表失败（角色名→码映射为空）: {}", e.getMessage());
        }
        return dict;
    }

    /**
     * 用户的容器权限数据（容器权限规则：以用户在容器中的团队角色为准）：
     * <ul>
     *   <li>{@code ck_team_member}：按容器关联团队加载用户在该团队的成员角色与角色中英文名/码
     *       （角色未命中显式授权时默认 {@code VIEWER}，保证团队成员可见、只读）；</li>
     *   <li>{@code ck_container_grant}：按角色授权（不针对具体用户）；仅当授权所在容器的
     *       团队中，用户当前持有的团队角色码命中该授权角色码时才生效。租户全局角色
     *       （{@code ck_role_member}）不再参与容器授权匹配（管理员豁免除外）。</li>
     * </ul>
     */
    private UserPermData loadUserPermData(User user, String tenantOid, RoleDict dict,
                                          Map<String, ContainerNode> byOid) {
        UserPermData data = new UserPermData();
        data.tenantOid = tenantOid;
        if (user == null) {
            return data;
        }
        // 1) 用户在所属团队中的团队角色（角色码按团队索引，供容器授权按容器团队匹配）
        if (!isBlank(user.getUsername())) {
            try {
                List<TeamMember> memberships = teamMemberMapper.selectByUserId(user.getUsername().trim());
                for (TeamMember m : memberships == null ? List.<TeamMember>of() : memberships) {
                    if (m == null || isBlank(m.getTeamOid())) {
                        continue;
                    }
                    // 团队成员身份本身即标记（角色名缺失时仍保证列表可见、默认只读）
                    data.memberTeamOids.add(m.getTeamOid());
                    String roleName = m.getRoleName() == null ? "" : m.getRoleName().trim();
                    if (roleName.isEmpty()) {
                        continue;
                    }
                    String roleCode = dict.codeForNameOrSelf(roleName);
                    data.teamRoleNamesByTeam
                            .computeIfAbsent(m.getTeamOid(), k -> new LinkedHashSet<>())
                            .add(roleName);
                    if (!isBlank(roleCode)) {
                        data.teamRoleCodesByTeam
                                .computeIfAbsent(m.getTeamOid(), k -> new LinkedHashSet<>())
                                .add(roleCode);
                    }
                }
            } catch (Exception e) {
                log.warn("读取用户团队成员关系失败（按无团队处理）: user={}, err={}",
                        user.getUsername(), e.getMessage());
            }
        }
        // 1.1) 企业资源库管理员清单：清单内用户对其所在资源库容器具备 ADMIN 档位
        if (!isBlank(user.getUsername()) && !isBlank(tenantOid)) {
            try {
                List<String> adminContainers =
                        resourceLibraryAdminMapper.selectContainerOidsByUser(tenantOid, user.getUsername().trim());
                for (String cid : adminContainers == null ? List.<String>of() : adminContainers) {
                    if (!isBlank(cid)) {
                        data.resourceAdminContainerOids.add(cid.trim());
                    }
                }
            } catch (Exception e) {
                log.warn("读取资源库管理员清单失败（按非资源库管理员处理）: user={}, err={}",
                        user.getUsername(), e.getMessage());
            }
        }
        // 2) 角色级容器授权：只认授权所在容器团队的成员角色（不认租户全局角色）
        if (!isBlank(tenantOid)) {
            try {
                List<ContainerGrant> grants = grantMapper.selectAll(tenantOid);
                for (ContainerGrant grant : grants == null ? List.<ContainerGrant>of() : grants) {
                    if (grant == null || isBlank(grant.getContainerOid()) || isBlank(grant.getRoleCode())) {
                        continue;
                    }
                    String containerOid = grant.getContainerOid().trim();
                    String roleCode = grant.getRoleCode().trim();
                    ContainerNode container = byOid == null ? null : byOid.get(containerOid);
                    String teamOid = container == null ? null : container.getTeamOid();
                    if (isBlank(teamOid)) {
                        continue;
                    }
                    Set<String> teamRoleCodes = data.teamRoleCodesByTeam.get(teamOid);
                    if (teamRoleCodes == null || !teamRoleCodes.contains(roleCode)) {
                        continue;
                    }
                    // 优先使用租户管理员在授权时选择的权限集；旧数据/未填写时回退到角色静态映射
                    Profile p = Profile.fromCode(grant.getProfile());
                    if (p == null) {
                        p = profileOfRoleCode(roleCode);
                    }
                    GrantSlice slice = new GrantSlice();
                    slice.profile = p;
                    slice.roleCode = roleCode;
                    slice.objectTypeCode = grant.getObjectTypeCode();
                    data.grantsByContainer
                            .computeIfAbsent(containerOid, k -> new ArrayList<>())
                            .add(slice);
                    data.grantRoleCodesByContainer
                            .computeIfAbsent(containerOid, k -> new LinkedHashSet<>())
                            .add(roleCode);
                    String roleName = dict.nameForCode(roleCode);
                    if (!isBlank(roleName)) {
                        data.grantRoleNamesByContainer
                                .computeIfAbsent(containerOid, k -> new LinkedHashSet<>())
                                .add(roleName);
                    }
                }
            } catch (Exception e) {
                log.warn("读取容器授权失败（按无授权处理）: user={}, err={}", user.getUsername(), e.getMessage());
            }
        }
        return data;
    }

    private Profile profileOfRoleCode(String roleCode) {
        if (isBlank(roleCode)) {
            return null;
        }
        String code = roleCode.trim();
        if (RoleProfileMapping.isAdminRole(code)) {
            return Profile.ADMIN;
        }
        return RoleProfileMapping.profileOf(code);
    }

    // ==================== 内部：容器树加载 ====================

    private String resolveTenantOid(User user) {
        String tenant = TenantContext.getOrNull();
        if (!isBlank(tenant)) {
            return tenant;
        }
        return user == null ? null : user.getTenantOid();
    }

    private List<ContainerNode> loadNodes(String tenantOid) {
        List<ContainerNode> nodes = new ArrayList<>();
        try {
            List<ContainerNode> lines = containerMetaMapper.selectAllProductLines();
            if (lines != null) nodes.addAll(lines);
        } catch (Exception e) {
            log.warn("加载产品系列容器失败（按空处理）: {}", e.getMessage());
        }
        try {
            List<ContainerNode> models = containerMetaMapper.selectAllProductModels();
            if (models != null) nodes.addAll(models);
        } catch (Exception e) {
            log.warn("加载产品型号容器失败（按空处理）: {}", e.getMessage());
        }
        if (!isBlank(tenantOid)) {
            try {
                List<ContainerNode> resources = containerMetaMapper.selectAllResourceContainers(tenantOid);
                if (resources != null) nodes.addAll(resources);
            } catch (Exception e) {
                log.warn("加载资源库容器失败（按空处理）: {}", e.getMessage());
            }
        }
        return nodes;
    }

    private Map<String, ContainerNode> indexNodes(List<ContainerNode> nodes) {
        Map<String, ContainerNode> map = new LinkedHashMap<>();
        for (ContainerNode node : nodes) {
            if (node != null && !isBlank(node.getOid())) {
                map.put(node.getOid(), node);
            }
        }
        return map;
    }

    // ==================== 内部：旧团队可见性口径（开关关闭时） ====================

    private Set<String> legacyVisibleOids(User user, List<ContainerNode> nodes,
                                          Map<String, ContainerNode> byOid) {
        Set<String> myTeams = new HashSet<>();
        if (!isBlank(user.getUsername())) {
            try {
                List<TeamMember> memberships = teamMemberMapper.selectByUserId(user.getUsername().trim());
                for (TeamMember m : memberships == null ? List.<TeamMember>of() : memberships) {
                    if (m != null && !isBlank(m.getTeamOid())) {
                        myTeams.add(m.getTeamOid());
                    }
                }
            } catch (Exception e) {
                log.warn("读取用户团队失败（按无团队处理）: {}", e.getMessage());
            }
        }
        Set<String> visible = new LinkedHashSet<>();
        for (ContainerNode node : nodes) {
            String type = normalizeType(node.getContainerType());
            if ("CORP_RESOURCE".equals(type)) {
                // 旧口径：资源库不做可见性限制
                visible.add(node.getOid());
            } else if ("PRODUCT_LINE".equals(type)) {
                if (!isBlank(node.getTeamOid()) && myTeams.contains(node.getTeamOid())) {
                    visible.add(node.getOid());
                    // 祖先补齐（树完整性）：父系列即便不在我团队也带出
                    addLineAncestors(node, byOid, visible);
                }
            } else if ("PRODUCT_MODEL".equals(type)) {
                if (!isBlank(node.getTeamOid()) && myTeams.contains(node.getTeamOid())) {
                    visible.add(node.getOid());
                } else if (parentLineTeamMatches(node.getParentOid(), byOid, myTeams)) {
                    visible.add(node.getOid());
                }
            }
        }
        return visible;
    }

    private void addLineAncestors(ContainerNode node, Map<String, ContainerNode> byOid, Set<String> visible) {
        String cursor = node.getParentOid();
        int guard = 0;
        while (!isBlank(cursor) && guard++ < 30) {
            ContainerNode parent = byOid.get(cursor);
            if (parent == null || !"PRODUCT_LINE".equals(normalizeType(parent.getContainerType()))) {
                break;
            }
            if (!visible.add(parent.getOid())) {
                break;
            }
            cursor = parent.getParentOid();
        }
    }

    private boolean parentLineTeamMatches(String parentLineOid, Map<String, ContainerNode> byOid,
                                          Set<String> myTeams) {
        String cursor = parentLineOid;
        int guard = 0;
        while (!isBlank(cursor) && guard++ < 30) {
            ContainerNode line = byOid.get(cursor);
            if (line == null || !"PRODUCT_LINE".equals(normalizeType(line.getContainerType()))) {
                return false;
            }
            if (!isBlank(line.getTeamOid()) && myTeams.contains(line.getTeamOid())) {
                return true;
            }
            cursor = line.getParentOid();
        }
        return false;
    }

    // ==================== 内部：系列/型号下的「我的角色」 ====================

    private static class RoleSets {
        final Set<String> codes = new LinkedHashSet<>();
        final Set<String> names = new LinkedHashSet<>();
    }

    private RoleSets resolveMyRolesUnder(String ownerOid) {
        RoleSets result = new RoleSets();
        String username = currentUsername();
        if (isBlank(username) || isBlank(ownerOid)) {
            return result;
        }
        User user = findUserByUsername(username);
        if (user == null) {
            // 兼容：无法解析用户 oid 时仍然可以按用户名走旧团队口径
            user = new User(username, username);
            user.setOid(null);
        }
        String tenantOid = resolveTenantOid(user);
        RoleDict dict = loadRoleDict();
        boolean strict = isContainerPermissionEnabled();

        ContainerNode owner = null;
        boolean isModel = false;
        try {
            owner = containerMetaMapper.selectProductModelByOid(ownerOid);
            if (owner != null) {
                isModel = true;
            } else {
                owner = containerMetaMapper.selectProductLineByOid(ownerOid);
            }
        } catch (Exception e) {
            log.warn("读取归属单元失败: owner={}, err={}", ownerOid, e.getMessage());
        }
        if (owner == null) {
            return result;
        }

        if (!strict) {
            // 旧口径：系列 = 本系列团队；型号 = 本型号团队 + 逐级父系列团队
            Set<String> teamOids = legacyOwnerTeamOids(owner, isModel);
            if (teamOids.isEmpty()) {
                return result;
            }
            try {
                List<TeamMember> memberships = teamMemberMapper.selectByUserId(username);
                for (TeamMember m : memberships == null ? List.<TeamMember>of() : memberships) {
                    if (m == null || isBlank(m.getTeamOid()) || !teamOids.contains(m.getTeamOid())) {
                        continue;
                    }
                    String roleName = m.getRoleName() == null ? "" : m.getRoleName().trim();
                    if (roleName.isEmpty()) {
                        continue;
                    }
                    result.names.add(roleName);
                    String code = dict.nameToCode.get(roleName);
                    if (!isBlank(code)) {
                        result.codes.add(code);
                    }
                }
            } catch (Exception e) {
                log.warn("读取团队成员角色失败: user={}, err={}", username, e.getMessage());
            }
            return result;
        }

        // 严格口径：容器树继承链（链上各容器的团队角色 + 由团队角色命中的容器授权角色码）
        List<ContainerNode> nodes = loadNodes(tenantOid);
        Map<String, ContainerNode> byOid = indexNodes(nodes);
        ContainerNode current = byOid.get(ownerOid);
        if (current == null) {
            current = owner;
        }
        UserPermData data = loadUserPermData(user, tenantOid, dict, byOid);
        Set<String> seen = new HashSet<>();
        int guard = 0;
        while (current != null && guard++ < 30 && seen.add(current.getOid())) {
            String teamOid = current.getTeamOid();
            if (!isBlank(teamOid)) {
                Set<String> names = data.teamRoleNamesByTeam.get(teamOid);
                if (names != null) result.names.addAll(names);
                Set<String> codes = data.teamRoleCodesByTeam.get(teamOid);
                if (codes != null) result.codes.addAll(codes);
            }
            Set<String> grantNames = data.grantRoleNamesByContainer.get(current.getOid());
            if (grantNames != null) result.names.addAll(grantNames);
            Set<String> grantCodes = data.grantRoleCodesByContainer.get(current.getOid());
            if (grantCodes != null) result.codes.addAll(grantCodes);
            if (current.isInheritDisabled()) {
                break;
            }
            String parentOid = current.getParentOid();
            current = isBlank(parentOid) ? null : byOid.get(parentOid);
        }
        return result;
    }

    private Set<String> legacyOwnerTeamOids(ContainerNode owner, boolean isModel) {
        Set<String> teamOids = new LinkedHashSet<>();
        if (!isBlank(owner.getTeamOid())) {
            teamOids.add(owner.getTeamOid());
        }
        if (!isModel) {
            return teamOids;
        }
        // 型号：逐级父系列团队
        String cursor = owner.getParentOid();
        int guard = 0;
        while (!isBlank(cursor) && guard++ < 30) {
            ContainerNode line;
            try {
                line = containerMetaMapper.selectProductLineByOid(cursor);
            } catch (Exception e) {
                log.warn("读取父系列失败: oid={}, err={}", cursor, e.getMessage());
                break;
            }
            if (line == null) {
                break;
            }
            if (!isBlank(line.getTeamOid())) {
                teamOids.add(line.getTeamOid());
            }
            cursor = line.getParentOid();
        }
        return teamOids;
    }

    private User findUserByUsername(String username) {
        try {
            return userMapper.selectByUsername(username);
        } catch (Exception e) {
            log.warn("按用户名查找用户失败: {} - {}", username, e.getMessage());
            return null;
        }
    }

    // ==================== 内部小工具 ====================

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String normalizeType(String type) {
        return type == null ? "" : type.trim().toUpperCase();
    }

    private static class RoleDict {
        final Map<String, String> nameToCode = new HashMap<>();
        final Map<String, String> codeToName = new HashMap<>();
        final Set<String> codes = new HashSet<>();

        String codeForNameOrSelf(String roleName) {
            if (isBlank(roleName)) {
                return null;
            }
            String trimmed = roleName.trim();
            String code = nameToCode.get(trimmed);
            if (!isBlank(code)) {
                return code;
            }
            String upper = trimmed.toUpperCase();
            if (codes.contains(upper)) {
                return upper;
            }
            return trimmed;
        }

        String nameForCode(String code) {
            if (isBlank(code)) {
                return null;
            }
            return codeToName.get(code.trim());
        }
    }

    private static class UserPermData {
        String tenantOid;
        final Map<String, List<GrantSlice>> grantsByContainer = new HashMap<>();
        final Map<String, Set<String>> grantRoleCodesByContainer = new HashMap<>();
        final Map<String, Set<String>> grantRoleNamesByContainer = new HashMap<>();
        final Set<String> memberTeamOids = new HashSet<>();
        /** 资源库管理员清单命中的资源库容器 oid（这些容器对当前用户按 ADMIN 档位） */
        final Set<String> resourceAdminContainerOids = new HashSet<>();
        final Map<String, Set<String>> teamRoleCodesByTeam = new HashMap<>();
        final Map<String, Set<String>> teamRoleNamesByTeam = new HashMap<>();
    }

    private static class GrantSlice {
        Profile profile;
        String roleCode;
        String objectTypeCode;
    }

    /** 类型定义层级索引（判断授权对象是否命中某对象类型时按需加载一次） */
    private class TypeHierarchy {
        boolean loaded;
        final Map<String, TypeDefinition> byCodeUpper = new HashMap<>();
        final Map<String, TypeDefinition> byOid = new HashMap<>();

        void ensureLoaded(String tenantOid) {
            if (loaded) {
                return;
            }
            loaded = true;
            if (isBlank(tenantOid)) {
                return;
            }
            try {
                List<TypeDefinition> types = typeDefinitionMapper.selectAll(tenantOid, tenantOid);
                for (TypeDefinition td : types == null ? List.<TypeDefinition>of() : types) {
                    if (td == null) {
                        continue;
                    }
                    if (!isBlank(td.getCode())) {
                        byCodeUpper.put(td.getCode().trim().toUpperCase(), td);
                    }
                    if (!isBlank(td.getOid())) {
                        byOid.put(td.getOid().trim(), td);
                    }
                }
            } catch (Exception e) {
                log.warn("加载类型定义树失败（授权对象匹配按仅精确匹配处理）: {}", e.getMessage());
            }
        }
    }
}
