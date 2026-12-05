/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.license.entity;

import cn.ck.plm.base.entity.BaseEntity;
import cn.ck.plm.base.entity.TenantEntity;

import java.time.LocalDateTime;

/** 插件向 CK-PLM 后端申请的 License 并发会话。 */
public class LicenseSession extends BaseEntity implements TenantEntity {

    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_RELEASED = "RELEASED";
    public static final String STATUS_EXPIRED = "EXPIRED";

    private String tenantOid;
    private String sessionToken;
    private String productCode;
    private String userOid;
    private String username;
    private String clientId;
    private String status = STATUS_ACTIVE;
    private LocalDateTime acquiredAt;
    private LocalDateTime lastHeartbeatAt;
    private LocalDateTime expiresAt;

    @Override
    public String getTenantOid() { return tenantOid; }
    @Override
    public void setTenantOid(String tenantOid) { this.tenantOid = tenantOid; }

    public String getSessionToken() { return sessionToken; }
    public void setSessionToken(String sessionToken) { this.sessionToken = sessionToken; }

    public String getProductCode() { return productCode; }
    public void setProductCode(String productCode) { this.productCode = productCode; }

    public String getUserOid() { return userOid; }
    public void setUserOid(String userOid) { this.userOid = userOid; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getClientId() { return clientId; }
    public void setClientId(String clientId) { this.clientId = clientId; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public LocalDateTime getAcquiredAt() { return acquiredAt; }
    public void setAcquiredAt(LocalDateTime acquiredAt) { this.acquiredAt = acquiredAt; }

    public LocalDateTime getLastHeartbeatAt() { return lastHeartbeatAt; }
    public void setLastHeartbeatAt(LocalDateTime lastHeartbeatAt) { this.lastHeartbeatAt = lastHeartbeatAt; }

    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
}
