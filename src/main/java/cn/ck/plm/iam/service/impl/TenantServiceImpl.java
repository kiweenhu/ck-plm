/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.iam.service.impl;

import cn.ck.plm.iam.dto.TenantRegistrationRequest;
import cn.ck.plm.iam.entity.Role;
import cn.ck.plm.iam.entity.Tenant;
import cn.ck.plm.iam.entity.User;
import cn.ck.plm.iam.mapper.RoleMapper;
import cn.ck.plm.iam.mapper.TenantMapper;
import cn.ck.plm.iam.service.api.NotificationService;
import cn.ck.plm.iam.service.api.TenantService;
import cn.ck.plm.iam.service.api.UserService;
import cn.ck.plm.iam.util.PasswordEncoder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * {@link TenantService} 的实现 —— 注册为 PENDING 状态，管理员审核通过后激活。
 */
@Service
public class TenantServiceImpl implements TenantService {

    private static final Logger log = LoggerFactory.getLogger(TenantServiceImpl.class);

    /** 租户管理员角色 code */
    private static final String TENANT_ADMIN_ROLE_CODE = "TENANT_ADMIN";

    private final TenantMapper tenantMapper;
    private final UserService userService;
    private final RoleMapper roleMapper;
    private final NotificationService notificationService;
    /** 角色隔离后需要"跨租户复制平台角色"（拦截器会按上下文改写 Mapper SQL，这类操作用 JDBC 显式写租户条件） */
    private final org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    public TenantServiceImpl(TenantMapper tenantMapper, UserService userService,
                              RoleMapper roleMapper, NotificationService notificationService,
                              org.springframework.jdbc.core.JdbcTemplate jdbcTemplate) {
        this.tenantMapper = tenantMapper;
        this.userService = userService;
        this.roleMapper = roleMapper;
        this.notificationService = notificationService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public void register(TenantRegistrationRequest request) {
        validateRequest(request);
        String tenantId = request.getTenantId().trim();
        String username = request.getAdminUsername().trim();

        if (tenantMapper.existsByTenantId(tenantId)) {
            throw new IllegalArgumentException("租户标识 '" + tenantId + "' 已存在");
        }
        if (userService.existsByUsername(username)) {
            throw new IllegalArgumentException("管理员用户名 '" + username + "' 已存在");
        }

        // 1. 创建租户（状态为 PENDING）
        Tenant tenant = new Tenant();
        tenant.setTenantId(tenantId);
        tenant.setName(request.getName() != null ? request.getName().trim() : tenantId);
        tenant.setContactName(request.getContactName());
        tenant.setContactEmail(request.getContactEmail());
        tenant.setContactPhone(request.getContactPhone() != null ? request.getContactPhone().trim() : null);
        tenant.setAdminUsername(username);
        tenant.setAdminDisplayName(request.getAdminDisplayName() != null
                ? request.getAdminDisplayName().trim() : username);
        tenantMapper.insert(tenant);
        log.info("租户注册申请已提交: tenantId={}, name={}, status=PENDING", tenantId, tenant.getName());

        // 2. 创建租户管理员用户（enabled=false，locked=true，审核通过前不可登录）
        // 设置 TenantContext 确保拦截器正确填充 tenant_oid
        cn.ck.plm.base.util.TenantContext.set(tenant.getOid());
        try {
            User admin = new User(username, tenant.getAdminDisplayName());
            admin.setEmail(request.getContactEmail());
            admin.setTenantOid(tenant.getOid());
            admin.setEnabled(false);
            admin.setLocked(true);
            userService.createWithEncodedPassword(admin, PasswordEncoder.encode(request.getAdminPassword()));
            log.info("租户管理员用户已创建(待审核): username={}, tenantOid={}", username, tenant.getOid());

            // 3. 绑定 TENANT_ADMIN 角色
            Role tenantAdminRole = roleMapper.selectByCode(TENANT_ADMIN_ROLE_CODE);
            if (tenantAdminRole != null) {
                userService.assignRole(admin.getOid(), tenantAdminRole.getOid());
                log.info("已分配 TENANT_ADMIN 角色: user={}", username);
            }
        } finally {
            cn.ck.plm.base.util.TenantContext.clear();
        }

        // 4. 通知平台管理员审核
        notificationService.sendToAdmins(
                "新租户注册申请",
                "租户「" + tenant.getName() + "」(" + tenantId + ") 已提交注册申请，请尽快审核。",
                "TENANT_REGISTRATION",
                "TENANT",
                tenant.getOid()
        );
    }

    @Override
    public List<Tenant> listPending() {
        return tenantMapper.selectPending();
    }

    @Override
    public int countPending() {
        return tenantMapper.countPending();
    }

    @Override
    public List<Tenant> listReviewed() {
        return tenantMapper.selectReviewed();
    }

    @Override
    @Transactional
    public void approve(String tenantOid, String approvedBy) {
        Tenant tenant = tenantMapper.selectByOid(tenantOid);
        if (tenant == null) {
            throw new IllegalArgumentException("租户不存在");
        }
        if (!tenant.isPending()) {
            throw new IllegalArgumentException("该租户不在待审核状态，当前状态: " + tenant.getStatus());
        }

        // 1. 激活租户状态
        tenant.setStatus(Tenant.STATUS_ACTIVE);
        tenant.setApprovedAt(LocalDateTime.now());
        tenant.setApprovedBy(approvedBy);
        tenantMapper.update(tenant);

        // 2. 激活租户管理员用户（设置 TenantContext 确保能查到该租户下的用户）
        cn.ck.plm.base.util.TenantContext.set(tenant.getOid());
        try {
            // 2.1 确保本租户有系统角色副本（角色已按租户隔离：TENANT_ADMIN 等必须各租户一份，
            //     否则下面的绑定查不到角色，租户管理员会"没有角色"）
            ensureSystemRoles(tenant.getOid());

            User admin = userService.findByUsername(tenant.getAdminUsername());
            if (admin != null) {
                admin.setEnabled(true);
                admin.setLocked(false);
                userService.update(admin);
                log.info("租户管理员已激活: username={}", tenant.getAdminUsername());
            } else {
                // 兼容存量数据：管理员用户未在注册时创建，此处补建
                log.warn("租户管理员用户不存在，补建: username={}", tenant.getAdminUsername());
                String password = tenant.getAdminPassword();
                if (password == null || password.isEmpty()) {
                    password = "123456";
                }
                admin = new User(tenant.getAdminUsername(), tenant.getAdminDisplayName());
                admin.setEmail(tenant.getContactEmail());
                admin.setTenantOid(tenant.getOid());
                admin.setEnabled(true);
                admin.setLocked(false);
                userService.createWithEncodedPassword(admin, password);
            }
            // 2.2 无条件确保管理员绑定到**本租户**的 TENANT_ADMIN（assignRole 幂等）。
            //     注册时租户还没有角色副本，那次绑定会落空 —— 审核通过是补齐它的正确时机。
            Role tenantAdminRole = roleMapper.selectByCode(TENANT_ADMIN_ROLE_CODE);
            if (tenantAdminRole != null) {
                userService.assignRole(admin.getOid(), tenantAdminRole.getOid());
            } else {
                log.warn("本租户缺少系统角色 {}（应在 ensureSystemRoles 中补齐），管理员未绑定角色: tenant={}",
                        TENANT_ADMIN_ROLE_CODE, tenant.getTenantId());
            }
        } finally {
            cn.ck.plm.base.util.TenantContext.clear();
        }

        log.info("租户审核通过: tenantId={}, oid={}, approvedBy={}", tenant.getTenantId(), tenant.getOid(), approvedBy);
    }

    /**
     * 确保目标租户拥有系统角色副本（除 PLATFORM_ADMIN 外的平台系统角色）。
     *
     * <p>角色按租户隔离（2026-10-11）后，新建租户不能复用平台的角色行：
     * 从**平台租户**复制缺失的系统角色（PLATFORM_ADMIN 为平台专属，不复制）。
     * 用 JDBC 直写并显式带两侧 tenant_oid —— 拦截器会按当前上下文改写 Mapper SQL，这里需要跨租户读平台行。
     */
    private void ensureSystemRoles(String tenantOid) {
        int created = jdbcTemplate.update(
                "INSERT INTO ck_role (oid, code, name, description, role_type, tenant_oid, creator, created_at, updater, updated_at) "
                        + "SELECT gen_random_uuid()::text, r.code, r.name, r.description, r.role_type, ?, 'system', now(), 'system', now() "
                        + "FROM ck_role r "
                        + "WHERE r.tenant_oid = ? AND r.role_type = 'PLATFORM' AND r.code <> 'PLATFORM_ADMIN' "
                        + "AND NOT EXISTS (SELECT 1 FROM ck_role x WHERE x.code = r.code AND x.tenant_oid = ?)",
                tenantOid, cn.ck.plm.base.util.TenantContext.PLATFORM_TENANT_OID, tenantOid);
        if (created > 0) {
            log.info("已为租户 {} 复制 {} 个系统角色副本", tenantOid, created);
        }
    }

    @Override
    @Transactional
    public void reject(String tenantOid, String rejectedBy, String reason) {
        Tenant tenant = tenantMapper.selectByOid(tenantOid);
        if (tenant == null) {
            throw new IllegalArgumentException("租户不存在");
        }
        if (!tenant.isPending()) {
            throw new IllegalArgumentException("该租户不在待审核状态，当前状态: " + tenant.getStatus());
        }

        // 1. 驳回租户
        tenant.setStatus(Tenant.STATUS_REJECTED);
        tenant.setRejectReason(reason);
        tenant.setApprovedBy(rejectedBy);
        tenant.setApprovedAt(LocalDateTime.now());
        tenantMapper.update(tenant);

        // 2. 禁用管理员用户（设置 TenantContext 确保能查到）
        cn.ck.plm.base.util.TenantContext.set(tenant.getOid());
        try {
            User admin = userService.findByUsername(tenant.getAdminUsername());
            if (admin != null) {
                admin.setEnabled(false);
                userService.update(admin);
            }
        } finally {
            cn.ck.plm.base.util.TenantContext.clear();
        }

        log.info("租户审核驳回: tenantId={}, reason={}, rejectedBy={}",
                tenant.getTenantId(), reason, rejectedBy);
    }

    @Override
    @Transactional
    public Tenant updateProfile(String oid, String name, String contactName, String contactEmail, String updater) {
        if (oid == null || oid.trim().isEmpty()) {
            throw new IllegalArgumentException("租户标识不能为空");
        }
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("企业名称不能为空");
        }
        Tenant tenant = tenantMapper.selectByOid(oid);
        if (tenant == null) {
            throw new IllegalArgumentException("租户不存在");
        }
        tenant.setName(name.trim());
        tenant.setContactName(contactName == null ? null : contactName.trim());
        tenant.setContactEmail(contactEmail == null ? null : contactEmail.trim());
        tenant.setUpdater(updater);
        int rows = tenantMapper.updateProfile(tenant);
        if (rows == 0) {
            throw new IllegalStateException("企业信息更新失败");
        }
        // selectByOid 的列清单不含 admin_password，这里仍显式清空，避免以后补列时把密码带出去
        tenant.setAdminPassword(null);
        log.info("企业信息已更新: tenantId={}, oid={}, by={}", tenant.getTenantId(), oid, updater);
        return tenant;
    }

    @Override
    public Tenant getByOid(String oid) {
        if (oid == null || oid.trim().isEmpty()) {
            return null;
        }
        return tenantMapper.selectByOid(oid);
    }

    @Override
    public Tenant getByTenantId(String tenantId) {
        if (tenantId == null || tenantId.trim().isEmpty()) {
            return null;
        }
        return tenantMapper.selectByTenantId(tenantId);
    }

    @Override
    public List<Tenant> listActive() {
        return tenantMapper.selectActive();
    }

    private void validateRequest(TenantRegistrationRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("注册信息不能为空");
        }
        if (request.getTenantId() == null || request.getTenantId().trim().isEmpty()) {
            throw new IllegalArgumentException("租户标识不能为空");
        }
        if (!request.getTenantId().trim().matches("^[a-zA-Z0-9][a-zA-Z0-9._-]{1,48}$")) {
            throw new IllegalArgumentException("租户标识只允许字母/数字/点/下划线/连字符，长度 2-49，以字母或数字开头");
        }
        // 联系电话选填；填了必须是合法号码：11 位手机号 / 带区号的固话（可带分机）/ 400、800 热线。
        // 与前端 Login.vue 的 PHONE_PATTERN 同一条规则（原来只校验字符集，"1501259622" 这种也能过）
        if (request.getContactPhone() != null && !request.getContactPhone().trim().isEmpty()) {
            String phone = request.getContactPhone().trim().replaceAll("\\s", "");
            if (!phone.matches("^(?:1[3-9]\\d{9}|0\\d{2,3}-?\\d{7,8}(?:-\\d{1,6})?|(?:400|800)-?\\d{3}-?\\d{4})$")) {
                throw new IllegalArgumentException("请输入有效联系电话（11 位手机号，或 0755-12345678 这样的固话）");
            }
        }
        if (request.getAdminUsername() == null || request.getAdminUsername().trim().isEmpty()) {
            throw new IllegalArgumentException("管理员用户名不能为空");
        }
        if (!request.getAdminUsername().trim().matches("^[a-zA-Z0-9][a-zA-Z0-9._@-]{2,49}$")) {
            throw new IllegalArgumentException("管理员用户名只允许字母/数字/点/下划线/@/连字符，长度 3-50，以字母或数字开头");
        }
        if (request.getAdminPassword() == null || request.getAdminPassword().length() < 4) {
            throw new IllegalArgumentException("管理员密码至少 4 位");
        }
    }
}
