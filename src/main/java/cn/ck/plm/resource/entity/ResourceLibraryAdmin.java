/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.resource.entity;

import java.time.LocalDateTime;

/**
 * 企业资源库管理员清单记录（{@code ck_resource_library_admin}）。
 *
 * <p>一行 = 某租户下某个资源库容器的一名管理员用户（{@code user_id} 存登录用户名，
 * 与 {@code ck_team_member.user_id} 口径一致）。清单内用户对该资源库容器具备 ADMIN 档位。
 */
public class ResourceLibraryAdmin {

    private String oid;
    private String tenantOid;
    private String containerOid;
    private String userId;
    private String creator;
    private LocalDateTime createdAt;

    public String getOid() { return oid; }
    public void setOid(String oid) { this.oid = oid; }

    public String getTenantOid() { return tenantOid; }
    public void setTenantOid(String tenantOid) { this.tenantOid = tenantOid; }

    public String getContainerOid() { return containerOid; }
    public void setContainerOid(String containerOid) { this.containerOid = containerOid; }

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public String getCreator() { return creator; }
    public void setCreator(String creator) { this.creator = creator; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
