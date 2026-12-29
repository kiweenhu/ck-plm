/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.annotation;

import cn.ck.plm.permission.model.Action;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 控制器写（或读）接口的权限声明 —— 由 {@code PermissionInterceptor} 在进入 Controller 前校验。
 *
 * <p>替代散落在各 Controller 里的 {@code ApiResponse.fail(403, ...)}，统一走
 * {@code PermissionService}。灰度开关 {@code CONTAINER_PERMISSION} 关闭时不生效（保持旧行为）。
 *
 * <h3>目标解析规则（拦截器）</h3>
 * <ul>
 *   <li>默认「对象目标」：取路径变量 {@code oid}（没有则取 body / 表单的 {@code entityOid}），
 *       再用 {@link #objectType()}（为空时尝试按 oid 探查托管对象表）解析所属容器，校验
 *       {@link #action()}。典型用于 update / rename / delete / checkout。</li>
 *   <li>{@link #containerTarget()} = true：「容器目标」：取路径 / 查询参数 / body 的
 *       {@code containerOid}（或 {@code parentOid}），直接校验容器上的 {@link #action()}。
 *       典型用于 create。</li>
 *   <li>{@link #checkTargetContainer()} = true：在对象目标校验之外，额外校验 body 中的
 *       {@code containerOid} 是否允许 {@link Action#CREATE}（move 变更归属容器时使用）。</li>
 *   <li>{@link #hosts()} 非空：仅当请求解析出的宿主码（如软类型统一入口的
 *       {@code typeDefinitionCode → root_type_code}）在名单内时才校验；不在名单内直接放行
 *       （避免误伤尚未纳入容器权限的宿主类型）。</li>
 * </ul>
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequirePermission {

    /** 需要校验的动作 */
    Action action();

    /**
     * 对象类型：PART / DOCUMENT / ENG_DOCUMENT / PRODUCT_LINE / PRODUCT_MODEL / CORP_RESOURCE 等。
     * 为空时由拦截器按请求推断（softtype 的 typeDefinitionCode、checkout 的 entityType），
     * 仍无法确定则用 oid 在托管对象表中探查。
     */
    String objectType() default "";

    /** true = 把请求里的目标当作容器本身（校验容器权限，典型用于创建） */
    boolean containerTarget() default false;

    /** true = 额外校验 body 中的目标容器 {@code containerOid} 上的 CREATE 权限（移动对象时用） */
    boolean checkTargetContainer() default false;

    /** 仅对这些宿主码生效（为空 = 不限制）；用于软类型统一入口按 typeDefinitionCode 解析宿主 */
    String[] hosts() default {};
}
