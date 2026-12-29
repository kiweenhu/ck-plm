/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.entity;

import cn.ck.plm.base.entity.BaseEntity;
import cn.ck.plm.base.entity.TenantEntity;

/**
 * 容器授权（表 {@code ck_container_grant}）—— 整个权限方案唯一新增的表。
 *
 * <p>一行 = 「某容器上的某个角色（{@code ck_role.code}）」，
 * 角色再经 {@code RoleProfileMapping} 换算成预设档位；不针对具体用户，
 * 所有拥有该角色的用户自动匹配这份授权。
 *
 * <p>容器指向 {@code ck_product_line / ck_product_model / ck_resource_container}；
 * 容器树单向继承（沿 {@code parent_oid} 向上），多档位取最大档（并集，不做拒绝）。
 */
public class ContainerGrant extends BaseEntity implements TenantEntity {

    /** 容器 oid */
    private String containerOid;

    /** 容器类型：PRODUCT_LINE / PRODUCT_MODEL / CORP_RESOURCE */
    private String containerType;

    /** 角色码（ck_role.code） */
    private String roleCode;

    /** 授权对象：模型定义树节点编码（ck_type_definition.code）；空表示不限对象类型 */
    private String objectTypeCode;

    /** 权限集（Profile：ADMIN / CONTRIBUTOR / REVIEWER / VIEWER），由租户管理员选择 */
    private String profile;

    /** 租户 oid */
    private String tenantOid;

    public String getContainerOid() { return containerOid; }
    public void setContainerOid(String containerOid) { this.containerOid = containerOid; }

    public String getContainerType() { return containerType; }
    public void setContainerType(String containerType) { this.containerType = containerType; }

    public String getRoleCode() { return roleCode; }
    public void setRoleCode(String roleCode) { this.roleCode = roleCode; }

    public String getObjectTypeCode() { return objectTypeCode; }
    public void setObjectTypeCode(String objectTypeCode) { this.objectTypeCode = objectTypeCode; }

    public String getProfile() { return profile; }
    public void setProfile(String profile) { this.profile = profile; }

    @Override
    public String getTenantOid() { return tenantOid; }

    @Override
    public void setTenantOid(String tenantOid) { this.tenantOid = tenantOid; }
}
