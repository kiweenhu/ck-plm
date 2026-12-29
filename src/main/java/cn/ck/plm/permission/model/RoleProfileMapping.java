/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.model;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 角色 → 预设档位的静态映射（代码常量，不建表、租户不可改）。
 *
 * <p>入参是 {@code ck_role.code}（容器授权行的 {@code role_code}，以及团队角色名经
 * {@code ck_role.name → code} 映射后的码）。未登记的角色按最保守的 {@link Profile#VIEWER} 处理
 * —— 宁严勿松：能看元数据，不能改。
 *
 * <p>系统管理员角色（{@code PLATFORM_ADMIN / TENANT_ADMIN / ADMIN}）不走本表，
 * 由 {@code PermissionService} 的管理员豁免直接按 {@link Profile#ADMIN} 处理。
 */
public final class RoleProfileMapping {

    /** 管理员豁免角色码（沿用现有口径） */
    public static final Set<String> ADMIN_ROLE_CODES =
            Set.of("PLATFORM_ADMIN", "TENANT_ADMIN", "ADMIN");

    /** 容器级「管理员」含义的角色码（除系统管理员外，产品经理/库管理员可维护容器） */
    private static final Map<String, Profile> MAPPING = new LinkedHashMap<>();

    static {
        // ADMIN：容器管理岗 —— 产品经理、资源库管理员
        MAPPING.put("PRODUCT_MANAGER", Profile.ADMIN);
        MAPPING.put("COMPONENT_LIBRARIAN", Profile.ADMIN);
        MAPPING.put("LIBRARIAN", Profile.ADMIN);
        MAPPING.put("CONTAINER_ADMIN", Profile.ADMIN);

        // CONTRIBUTOR：各工程/设计岗位（能建、能改、能检出，不能删）
        for (String code : new String[]{
                "ENGINEER",
                "SYSTEM_ENGINEER",
                "HARDWARE_ENGINEER",
                "HARDWARE_LEAD",
                "ME_ENGINEER",
                "SW_ENGINEER",
                "COMPONENT_ENGINEER",
                "PROCESS_ENGINEER",
                "TEST_ENGINEER",
                "SOURCING_ENGINEER",
                "IQC_ENGINEER",
                "RELIABILITY_ENGINEER",
                "NPI_ENGINEER",
                "IPDT_LEADER"
        }) {
            MAPPING.put(code, Profile.CONTRIBUTOR);
        }

        // REVIEWER：评审 / 质量 / 项目管理（可读可下载，不写）
        for (String code : new String[]{
                "QUALITY_ENGINEER",
                "QA",
                "PROJECT_MANAGER"
        }) {
            MAPPING.put(code, Profile.REVIEWER);
        }

        // VIEWER：外部人员 / 决策者（只读，不可下载源文件）
        for (String code : new String[]{
                "EXTERNAL_ROLE",
                "DECISION_MAKER"
        }) {
            MAPPING.put(code, Profile.VIEWER);
        }
    }

    private RoleProfileMapping() {
    }

    /** 角色码 → 档位；未登记角色按 VIEWER（最保守）处理 */
    public static Profile profileOf(String roleCode) {
        if (roleCode == null) {
            return Profile.VIEWER;
        }
        String normalized = roleCode.trim().toUpperCase();
        Profile profile = MAPPING.get(normalized);
        return profile != null ? profile : Profile.VIEWER;
    }

    /** 是否系统管理员豁免角色 */
    public static boolean isAdminRole(String roleCode) {
        return roleCode != null && ADMIN_ROLE_CODES.contains(roleCode.trim().toUpperCase());
    }

    /** 全部已登记角色码（诊断 / 文档用） */
    public static Set<String> mappedRoleCodes() {
        return Set.copyOf(MAPPING.keySet());
    }
}
