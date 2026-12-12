/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.license.service.impl;

import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.base.util.UserContext;
import cn.ck.plm.iam.entity.Tenant;
import cn.ck.plm.iam.entity.User;
import cn.ck.plm.iam.mapper.TenantMapper;
import cn.ck.plm.iam.service.api.UserService;
import cn.ck.plm.license.LicenseException;
import cn.ck.plm.license.dto.LicenseKeyClaims;
import cn.ck.plm.license.entity.LicenseEntitlement;
import cn.ck.plm.license.entity.LicenseSession;
import cn.ck.plm.license.mapper.LicenseEntitlementMapper;
import cn.ck.plm.license.mapper.LicenseSessionMapper;
import cn.ck.plm.license.service.api.LicenseService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** License 认证实现：后端只持有公钥验签，授权与并发会话存在数据库。 */
@Service
public class LicenseServiceImpl implements LicenseService {

    private static final Logger log = LoggerFactory.getLogger(LicenseServiceImpl.class);

    public static final String DEFAULT_PRODUCT_CODE = "CREO_INTEGRATION";
    /** 管理员概览的「全部产品」范围标记：汇总租户下所有已授权产品 */
    public static final String ALL_PRODUCTS = "ALL";
    private static final String PREFIX = "CKPLM2";
    private static final int LEASE_SECONDS = 300;

    private final LicenseEntitlementMapper entitlementMapper;
    private final LicenseSessionMapper sessionMapper;
    private final UserService userService;
    private final TenantMapper tenantMapper;
    private final ObjectMapper objectMapper;

    @Value("${plm.license.public-key:}")
    private String publicKeyBase64;

    public LicenseServiceImpl(LicenseEntitlementMapper entitlementMapper,
                              LicenseSessionMapper sessionMapper,
                              UserService userService,
                              TenantMapper tenantMapper,
                              ObjectMapper objectMapper) {
        this.entitlementMapper = entitlementMapper;
        this.sessionMapper = sessionMapper;
        this.userService = userService;
        this.tenantMapper = tenantMapper;
        this.objectMapper = objectMapper;
    }

    private String normalizeProduct(String productCode) {
        return productCode == null || productCode.trim().isEmpty()
                ? DEFAULT_PRODUCT_CODE : productCode.trim().toUpperCase();
    }

    /** 空值或 ALL 表示不限定产品（管理员概览的多产品场景） */
    private boolean isAllProducts(String productCode) {
        return productCode == null || productCode.trim().isEmpty()
                || ALL_PRODUCTS.equalsIgnoreCase(productCode.trim());
    }

    private String currentUserOid() {
        User user = userService.findByUsername(UserContext.get());
        return user != null ? user.getOid() : null;
    }

    // ==================== License Key 验签 ====================

    @Override
    public LicenseKeyClaims parseAndVerify(String licenseKey) {
        if (licenseKey == null || licenseKey.trim().isEmpty()) {
            throw new LicenseException(400, "License Key 不能为空");
        }
        if (publicKeyBase64 == null || publicKeyBase64.trim().isEmpty()) {
            throw new LicenseException(500, "后端未配置 plm.license.public-key，无法验签");
        }
        String[] parts = licenseKey.trim().split("\\.");
        if (parts.length != 3 || !PREFIX.equals(parts[0])) {
            throw new LicenseException(400, "License Key 格式无效，应为 CKPLM2.<payload>.<signature>");
        }
        try {
            final Base64.Decoder urlDecoder = Base64.getUrlDecoder();
            byte[] payload = urlDecoder.decode(parts[1]);
            byte[] signature = urlDecoder.decode(parts[2]);

            byte[] keyDer = Base64.getDecoder().decode(publicKeyBase64.replaceAll("\\s", ""));
            PublicKey publicKey = KeyFactory.getInstance("EC")
                    .generatePublic(new X509EncodedKeySpec(keyDer));
            Signature verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(publicKey);
            verifier.update(payload);
            if (!verifier.verify(signature)) {
                throw new LicenseException(403, "License Key 签名校验失败，请确认由授权签发器生成");
            }

            JsonNode node = objectMapper.readTree(payload);
            LicenseKeyClaims claims = new LicenseKeyClaims();
            claims.setLicenseId(text(node, "licenseId"));
            claims.setTenantId(text(node, "tenantId"));
            claims.setProductCode(text(node, "productCode"));
            Integer seats = node.hasNonNull("seatCount") ? node.get("seatCount").asInt() : null;
            claims.setSeatCount(seats);
            claims.setValidFrom(dateTime(node, "validFrom", false));
            claims.setValidUntil(dateTime(node, "validUntil", true));
            claims.setNote(text(node, "note"));

            if (claims.getProductCode() == null || claims.getProductCode().trim().isEmpty()) {
                throw new LicenseException(400, "License Key 缺少 productCode");
            }
            if (claims.getSeatCount() == null || claims.getSeatCount() <= 0) {
                throw new LicenseException(400, "License Key 缺少有效 seatCount");
            }
            claims.setProductCode(claims.getProductCode().trim().toUpperCase());

            // Key 中的 tenantId 是租户标识（如 CKAI-TECH），不是数据库 oid。
            // 签发器也用租户标识签发，必须用同一口径匹配。
            String tenantId = claims.getTenantId();
            if (tenantId != null && !tenantId.trim().isEmpty() && !"*".equals(tenantId.trim())) {
                Tenant currentTenant = tenantMapper.selectByOid(TenantContext.get());
                String currentTenantId = currentTenant == null ? null : currentTenant.getTenantId();
                if (currentTenantId == null || !currentTenantId.equalsIgnoreCase(tenantId.trim())) {
                    throw new LicenseException(403, "License Key 不属于当前租户");
                }
            }
            return claims;
        } catch (LicenseException e) {
            throw e;
        } catch (Exception e) {
            throw new LicenseException(400, "License Key 解析失败: " + e.getMessage());
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private LocalDateTime dateTime(JsonNode node, String field, boolean endOfDay) {
        String value = text(node, field);
        if (value == null || value.trim().isEmpty()) return null;
        value = value.trim();
        try {
            return LocalDateTime.parse(value, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (Exception ignored) {
            // 兼容签发器传入 yyyy-MM-dd
        }
        try {
            LocalDate date = LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE);
            return endOfDay ? date.atTime(23, 59, 59) : date.atStartOfDay();
        } catch (Exception ignored) {
            return null;
        }
    }

    @Override
    public Map<String, Object> parseResponse(String licenseKey) {
        LicenseKeyClaims c = parseAndVerify(licenseKey);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("productCode", c.getProductCode());
        data.put("seatCount", c.getSeatCount());
        data.put("validFrom", c.getValidFrom());
        data.put("validUntil", c.getValidUntil());
        data.put("tenantId", c.getTenantId());
        data.put("note", c.getNote());
        return data;
    }

    @Override
    @Transactional
    public LicenseEntitlement saveEntitlement(String licenseKey, String note) {
        LicenseKeyClaims claims = parseAndVerify(licenseKey);
        LicenseEntitlement existing =
                entitlementMapper.selectByProduct(TenantContext.get(), claims.getProductCode());
        LicenseEntitlement entitlement = existing == null ? new LicenseEntitlement() : existing;
        entitlement.setTenantOid(TenantContext.get());
        entitlement.setProductCode(claims.getProductCode());
        entitlement.setLicenseKey(licenseKey.trim());
        entitlement.setLicenseId(claims.getLicenseId());
        entitlement.setSeatCount(claims.getSeatCount());
        entitlement.setValidFrom(claims.getValidFrom());
        entitlement.setValidUntil(claims.getValidUntil());
        entitlement.setStatus(LicenseEntitlement.STATUS_ACTIVE);
        entitlement.setNote(note != null ? note : claims.getNote());
        if (existing == null) entitlementMapper.insert(entitlement);
        else entitlementMapper.update(entitlement);
        return entitlementMapper.selectByProduct(TenantContext.get(), claims.getProductCode());
    }

    // ==================== 插件会话 ====================

    @Override
    @Transactional
    public Map<String, Object> acquire(String productCode, String clientId) {
        String product = normalizeProduct(productCode);
        String tenant = TenantContext.get();
        String username = UserContext.get();
        LocalDateTime now = LocalDateTime.now();

        LicenseEntitlement entitlement = entitlementMapper.selectForUpdate(tenant, product);
        if (entitlement == null) {
            throw new LicenseException(403, "当前租户未导入 " + product + " License，请联系管理员");
        }
        // 唯一真相源：数据库里的 seat_count / product_code / valid_* 只是导入时的缓存，
        // 私有化部署下客户可直接改库，运行时必须以签名 Key 的验签结果为准。
        LicenseKeyClaims claims = parseAndVerify(entitlement.getLicenseKey());
        if (!product.equals(claims.getProductCode())) {
            throw new LicenseException(403, product + " License Key 与产品码不一致");
        }
        if (!LicenseEntitlement.STATUS_ACTIVE.equals(entitlement.getStatus())) {
            throw new LicenseException(403, product + " License 已停用，请联系管理员");
        }
        int seats = claims.getSeatCount() == null ? 0 : claims.getSeatCount();
        if (seats <= 0) {
            throw new LicenseException(403, product + " License 并发席位为 0，请扩充 License");
        }
        if (claims.getValidFrom() != null && now.isBefore(claims.getValidFrom())) {
            throw new LicenseException(403, product + " License 尚未生效");
        }
        if (claims.getValidUntil() != null && now.isAfter(claims.getValidUntil())) {
            throw new LicenseException(403, product + " License 已过期，请续费");
        }

        sessionMapper.expireStale(tenant, product, now);
        int activeUsers = sessionMapper.countActiveUsers(tenant, product, now);
        if (activeUsers >= seats) {
            throw new LicenseException(423, "当前同时在线人数已超过购买的 " + seats
                    + " 个席位，请扩充 License 或稍后重试");
        }

        LicenseSession session = new LicenseSession();
        session.setTenantOid(tenant);
        session.setSessionToken(UUID.randomUUID().toString());
        session.setProductCode(product);
        session.setUserOid(currentUserOid());
        session.setUsername(username);
        session.setClientId(clientId);
        session.setStatus(LicenseSession.STATUS_ACTIVE);
        session.setAcquiredAt(now);
        session.setLastHeartbeatAt(now);
        session.setExpiresAt(now.plusSeconds(LEASE_SECONDS));
        sessionMapper.insert(session);

        log.info("License acquired: product={} user={} client={} active={}/{} token={}",
                product, username, clientId, activeUsers + 1, seats, session.getSessionToken());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("sessionToken", session.getSessionToken());
        data.put("productCode", product);
        data.put("expiresAt", session.getExpiresAt());
        data.put("leaseSeconds", LEASE_SECONDS);
        data.put("seatCount", seats);
        data.put("activeCount", activeUsers + 1);
        data.put("remainingSeats", Math.max(0, seats - activeUsers - 1));
        return data;
    }

    @Override
    @Transactional
    public Map<String, Object> renew(String sessionToken) {
        if (sessionToken == null || sessionToken.trim().isEmpty()) {
            throw new LicenseException(401, "缺少 License sessionToken，请重新注册服务器");
        }
        LicenseSession session = sessionMapper.selectByToken(sessionToken.trim());
        if (session == null || !TenantContext.get().equals(session.getTenantOid())) {
            throw new LicenseException(401, "License 会话无效，请重新注册服务器");
        }
        LocalDateTime now = LocalDateTime.now();
        if (!LicenseSession.STATUS_ACTIVE.equals(session.getStatus())
                || session.getExpiresAt() == null || !session.getExpiresAt().isAfter(now)) {
            throw new LicenseException(401, "License 会话已过期，请重新申请席位");
        }
        session.setLastHeartbeatAt(now);
        session.setExpiresAt(now.plusSeconds(LEASE_SECONDS));
        sessionMapper.update(session);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("sessionToken", session.getSessionToken());
        data.put("productCode", session.getProductCode());
        data.put("expiresAt", session.getExpiresAt());
        data.put("leaseSeconds", LEASE_SECONDS);
        return data;
    }

    @Override
    @Transactional
    public void release(String sessionToken) {
        if (sessionToken == null || sessionToken.trim().isEmpty()) return;
        LicenseSession session = sessionMapper.selectByToken(sessionToken.trim());
        if (session == null || !TenantContext.get().equals(session.getTenantOid())) return;
        sessionMapper.releaseByToken(sessionToken.trim(), LocalDateTime.now(), UserContext.get());
        log.info("License released: product={} user={} token={}",
                session.getProductCode(), session.getUsername(), sessionToken);
    }

    @Override
    public Map<String, Object> status(String productCode) {
        String tenant = TenantContext.get();
        LocalDateTime now = LocalDateTime.now();
        // 管理员概览默认看「全部产品」：企业可能同时购买 CREO / Cadence / SW 等多种授权
        if (isAllProducts(productCode)) {
            return aggregateStatus(tenant, now);
        }
        String product = normalizeProduct(productCode);
        LicenseEntitlement entitlement = entitlementMapper.selectByProduct(tenant, product);
        sessionMapper.expireStale(tenant, product, now);
        int activeUsers = sessionMapper.countActiveUsers(tenant, product, now);

        // 展示同样以 Key 为准，避免改库后页面显示被篡改的假授权信息
        int seats = 0;
        LocalDateTime validFrom = null;
        LocalDateTime validUntil = null;
        boolean licensed = false;
        if (entitlement != null && LicenseEntitlement.STATUS_ACTIVE.equals(entitlement.getStatus())) {
            LicenseKeyClaims claims = parseAndVerify(entitlement.getLicenseKey());
            seats = claims.getSeatCount() == null ? 0 : claims.getSeatCount();
            validFrom = claims.getValidFrom();
            validUntil = claims.getValidUntil();
            licensed = product.equals(claims.getProductCode());
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("productCode", product);
        data.put("licensed", licensed);
        data.put("seatCount", seats);
        data.put("activeCount", activeUsers);
        data.put("remainingSeats", Math.max(0, seats - activeUsers));
        data.put("validFrom", validFrom);
        data.put("validUntil", validUntil);
        data.put("activeSessions", sessionMapper.selectActiveByProduct(tenant, product, now));
        return data;
    }

    /**
     * 汇总租户下全部已授权产品：席位与占用相加，有效期取并集（任一产品不限则整体不限）；
     * 席位/有效期同样以签名 Key 的验签结果为准。
     */
    private Map<String, Object> aggregateStatus(String tenant, LocalDateTime now) {
        List<LicenseEntitlement> entitlements = entitlementMapper.selectByTenant(tenant);
        int seats = 0;
        int activeUsers = 0;
        int licensedProducts = 0;
        boolean unboundedFrom = false;
        boolean unboundedUntil = false;
        LocalDateTime validFrom = null;
        LocalDateTime validUntil = null;
        for (LicenseEntitlement e : entitlements) {
            LicenseKeyClaims claims;
            try {
                claims = parseAndVerify(e.getLicenseKey());
            } catch (LicenseException ex) {
                log.warn("License 授权 Key 验签失败: oid={}, {}", e.getOid(), ex.getMessage());
                continue;
            }
            String product = claims.getProductCode();
            sessionMapper.expireStale(tenant, product, now);
            activeUsers += sessionMapper.countActiveUsers(tenant, product, now);
            if (!LicenseEntitlement.STATUS_ACTIVE.equals(e.getStatus())) continue;

            licensedProducts++;
            seats += claims.getSeatCount() == null ? 0 : claims.getSeatCount();
            if (claims.getValidFrom() == null) {
                unboundedFrom = true;
            } else if (!unboundedFrom
                    && (validFrom == null || claims.getValidFrom().isBefore(validFrom))) {
                validFrom = claims.getValidFrom();
            }
            if (claims.getValidUntil() == null) {
                unboundedUntil = true;
            } else if (!unboundedUntil
                    && (validUntil == null || claims.getValidUntil().isAfter(validUntil))) {
                validUntil = claims.getValidUntil();
            }
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("productCode", ALL_PRODUCTS);
        data.put("licensed", licensedProducts > 0);
        data.put("licensedProducts", licensedProducts);
        data.put("seatCount", seats);
        data.put("activeCount", activeUsers);
        data.put("remainingSeats", Math.max(0, seats - activeUsers));
        data.put("validFrom", unboundedFrom ? null : validFrom);
        data.put("validUntil", unboundedUntil ? null : validUntil);
        data.put("activeSessions", sessionMapper.selectActiveByTenant(tenant, now));
        return data;
    }

    @Override
    public List<LicenseEntitlement> listEntitlements() {
        List<LicenseEntitlement> list = entitlementMapper.selectByTenant(TenantContext.get());
        for (LicenseEntitlement e : list) {
            try {
                // 列表展示以 Key 为准；数据库字段只是导入缓存
                LicenseKeyClaims claims = parseAndVerify(e.getLicenseKey());
                e.setProductCode(claims.getProductCode());
                e.setSeatCount(claims.getSeatCount());
                e.setValidFrom(claims.getValidFrom());
                e.setValidUntil(claims.getValidUntil());
            } catch (LicenseException ex) {
                log.warn("License 授权 Key 验签失败: oid={}, {}", e.getOid(), ex.getMessage());
                e.setSeatCount(0);
                e.setStatus(LicenseEntitlement.STATUS_DISABLED);
            }
        }
        return list;
    }

    @Override
    public List<LicenseSession> listActiveSessions(String productCode) {
        String tenant = TenantContext.get();
        LocalDateTime now = LocalDateTime.now();
        if (isAllProducts(productCode)) {
            return sessionMapper.selectActiveByTenant(tenant, now);
        }
        return sessionMapper.selectActiveByProduct(tenant, normalizeProduct(productCode), now);
    }
}
