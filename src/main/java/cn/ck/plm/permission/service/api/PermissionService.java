/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.service.api;

import cn.ck.plm.permission.dto.ObjectContainerRef;
import cn.ck.plm.permission.model.Action;
import cn.ck.plm.permission.model.Profile;

import java.util.Set;
import java.util.function.BiPredicate;

/**
 * 统一鉴权入口（不引入 Spring Security）—— 「容器 × 角色 → 预设档位」的唯一真源。
 *
 * <h3>判定规则</h3>
 * <ol>
 *   <li><b>切换开关</b>：租户级能力 {@code CONTAINER_PERMISSION}（{@code ck_tenant_capability}）。
 *       开关关闭 = 过渡期回退（保持原有行为：同租户业务对象可写、系列/型号按旧团队逻辑可见）；
 *       开关开启 = 新模型生效（授权来自 {@code ck_container_grant} + 过渡期兼容读取
 *       {@code ck_team_member} 团队角色，沿容器树单向继承，无授权默认拒绝）。</li>
 *   <li><b>管理员豁免</b>：{@code PLATFORM_ADMIN / TENANT_ADMIN / ADMIN} 直接按 ADMIN；
 *       系统身份（{@code UserContext} = {@code system}）一律放行。</li>
 *   <li><b>继承</b>：对象 → 所属容器 C → 沿 {@code parent_oid} 向上；子容器标记
 *       {@code inherit_disabled} 时停止向上。取命中授权中权限最大档位（并集，不做拒绝）。</li>
 *   <li><b>默认拒绝</b>：容器链上一条授权都没有 → 非管理员不可见/不可写。</li>
 * </ol>
 *
 * <h3>过渡期兼容</h3>
 * <p>不迁移历史数据：容器关联团队（{@code ck_product_line.team_oid} /
 * {@code ck_product_model.team_oid} / {@code ck_resource_container.team_oid}）上的
 * {@code ck_team_member} 成员按「该容器上的一份授权」参与同一判定（角色名先经
 * {@code ck_role.name → code} 映射成角色码，再换算档位），因此开启开关后既有团队成员
 * 不会突然失去访问权。
 */
public interface PermissionService {

    /** 灰度开关能力码 */
    String CAPABILITY_CODE = "CONTAINER_PERMISSION";

    // ==================== 核心接口（方案 3.4） ====================

    /**
     * 判断用户对某业务对象是否有指定动作权限。
     *
     * @param userOid    用户 oid（ck_user.oid）
     * @param objectOid  业务对象 oid；当 objectType 为容器类型时即容器 oid
     * @param objectType 对象类型：PART / DOCUMENT / ENG_DOCUMENT / ECAD_SCHEMATIC /
     *                   PRODUCT_LINE / PRODUCT_MODEL / CORP_RESOURCE 等；为空时按 oid 在
     *                   已知对象表中探查
     * @param action     动作
     */
    boolean can(String userOid, String objectOid, String objectType, Action action);

    /** 判断用户对容器（含父容器继承）是否有指定动作权限 */
    boolean canOnContainer(String userOid, String containerOid, Action action);

    /**
     * 判断用户对容器内某模型对象类型是否有指定动作权限。
     * objectTypeCode 为空时等价于不按对象类型过滤（与三参版本一致）。
     */
    boolean canOnContainer(String userOid, String containerOid, String objectTypeCode, Action action);

    /**
     * 用户在某动作下可见的容器 oid 集合（读侧列表过滤用）。
     *
     * @return {@code null} 表示不限制（管理员 / 系统身份）；非管理员返回可见 oid 集合（可能为空集）
     */
    Set<String> visibleContainerOids(String userOid, Action action);

    // ==================== 当前登录用户便捷方法 ====================

    boolean can(String objectOid, String objectType, Action action);

    boolean canOnContainer(String containerOid, Action action);

    boolean canOnContainerType(String containerOid, String objectTypeCode, Action action);

    /**
     * 当前用户在某容器 + 模型对象类型上的允许动作集合（供前端菜单/按钮显隐）。
     * 管理员 / 系统身份 / 开关关闭返回全部动作；无授权返回空集合。
     */
    Set<Action> allowedActions(String containerOid, String objectTypeCode);

    /**
     * 读侧列表批量过滤：返回当前用户对「容器 oid + 模型对象类型编码」的动作判定器。
     * 一次加载权限数据，避免逐条查询；管理员 / 系统身份 / 开关关闭时恒为 true。
     */
    BiPredicate<String, String> containerObjectAccess(Action action);

    Set<String> visibleContainerOids(Action action);

    /** 当前登录用户是否管理员 */
    boolean isAdmin();

    /** 指定用户是否管理员 */
    boolean isAdmin(String userOid);

    /** 当前租户是否启用了新权限模型（灰度开关） */
    boolean isContainerPermissionEnabled();

    /** 当前登录用户是否为系统身份（内部调用 / 凭据放行） */
    boolean isSystemPrincipal();

    // ==================== 辅助查询 ====================

    /**
     * 用户在某容器上的有效档位（沿容器树继承取最大）；无授权返回 null。
     * 注意：管理员返回 ADMIN；该查询不受灰度开关影响（供管理页预览与收敛逻辑使用）。
     */
    Profile effectiveProfile(String userOid, String containerOid);

    /**
     * 当前用户在产品系列 / 型号（容器）下的角色码集合。
     * 开关关闭：保持原团队口径（系列只看本团队；型号看本型号团队 + 逐级父系列团队）；
     * 开关开启：团队角色 + 容器链上的 grant 角色码。
     */
    Set<String> myRoleCodesUnder(String ownerOid);

    /** 当前用户在产品系列 / 型号下的角色名（中文）集合，口径同上 */
    Set<String> myRoleNamesUnder(String ownerOid);

    /** 解析业务对象所属容器（找不到返回 null） */
    ObjectContainerRef resolveObjectContainer(String objectOid, String objectType);

    /** 当前用户名 → 用户 oid（取不到返回 null） */
    String currentUserOid();

    /** 用户名 → 用户 oid（取不到返回 null） */
    String resolveUserOid(String username);
}
