/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.dto;

import java.time.LocalDateTime;

/**
 * 容器授权管理页的出参：在原始 grant 行上补齐角色名 / 档位，便于展示。
 */
public class ContainerGrantVO {

    private String oid;
    private String containerOid;
    private String containerType;
    private String roleCode;
    private String roleName;
    /** 授权对象：模型定义树节点编码 / 名称 */
    private String objectTypeCode;
    private String objectTypeName;
    /** 由授权时选择的权限集 */
    private String profile;
    private String creator;
    private LocalDateTime createdAt;

    public String getOid() { return oid; }
    public void setOid(String oid) { this.oid = oid; }

    public String getContainerOid() { return containerOid; }
    public void setContainerOid(String containerOid) { this.containerOid = containerOid; }

    public String getContainerType() { return containerType; }
    public void setContainerType(String containerType) { this.containerType = containerType; }

    public String getRoleCode() { return roleCode; }
    public void setRoleCode(String roleCode) { this.roleCode = roleCode; }

    public String getRoleName() { return roleName; }
    public void setRoleName(String roleName) { this.roleName = roleName; }

    public String getObjectTypeCode() { return objectTypeCode; }
    public void setObjectTypeCode(String objectTypeCode) { this.objectTypeCode = objectTypeCode; }

    public String getObjectTypeName() { return objectTypeName; }
    public void setObjectTypeName(String objectTypeName) { this.objectTypeName = objectTypeName; }

    public String getProfile() { return profile; }
    public void setProfile(String profile) { this.profile = profile; }

    public String getCreator() { return creator; }
    public void setCreator(String creator) { this.creator = creator; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
