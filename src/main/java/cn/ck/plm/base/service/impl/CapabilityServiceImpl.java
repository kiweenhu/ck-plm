/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.base.service.impl;

import cn.ck.plm.base.entity.TenantCapability;
import cn.ck.plm.base.mapper.TenantCapabilityMapper;
import cn.ck.plm.base.pack.capability.PlatformCapabilities;
import cn.ck.plm.base.pack.loader.IndustryPackLoader;
import cn.ck.plm.base.pack.model.PackSource;
import cn.ck.plm.base.service.api.CapabilityService;
import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.base.util.UserContext;
import cn.ck.plm.iam.entity.Tenant;
import cn.ck.plm.iam.mapper.TenantMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link CapabilityService} 的实现。
 *
 * <p>租户显式传入（与 {@code TenantCapabilityMapper} 的口径一致）：账本的写入方就写明
 * "不必依赖自动注入"，读侧也照此办理，避免"当前上下文租户"与"目标租户"不一致时的意外。
 *
 * <h3>能力账本自愈（2026-11-27）</h3>
 * <p>现象：租户已选 IPD 行业，但系列/型号页「交付件 / 阶段门 / 整机视图」入口消失。
 * 根因：这些能力是后登记到 {@link PlatformCapabilities} 的，若该租户在登记前完成初始化，
 * 或只改了租户行业字段而未重装 IPD 包，{@code ck_tenant_capability} 里就缺对应行 ——
 * 入口按账本判定，于是整批消失（见 CHANGELOG 1397 行）。
 *
 * <p>修复：读账本前做一次<b>幂等自愈</b> —— 对"已选 IPD 行业（devMethodCode=IPD / industryPackCode
 * 指向 smart-hardware-ipd）"且账本缺行的租户，按 IPD 包 {@code capabilities.json} 补写
 * （仅平台已实现、默认开启的能力）。同样尊重管理员手动关闭：账本已有行（enabled=false）不覆盖。
 * 每个租户串行自愈一次；失败或条件未就绪不占位，下次读可重试。
 */
@Service
public class CapabilityServiceImpl implements CapabilityService {

    private static final Logger log = LoggerFactory.getLogger(CapabilityServiceImpl.class);

    /** IPD 行业包坐标（用于自愈时定位能力声明） */
    private static final String IPD_PACK_ID = "smart-hardware-ipd@1.0.0";

    private final TenantCapabilityMapper capabilityMapper;
    private final TenantMapper tenantMapper;
    private final IndustryPackLoader packLoader;

    /**
     * 已成功自愈过的租户 → Boolean.TRUE。
     * <p>用 computeIfAbsent 而不是"先 add 占位再补写"：同一租户的并发 /api/capabilities
     * 必须等同一次自愈真正写完账本再往下读，否则先放行的请求会读到补行前的旧账本。
     * 前端只要拿到非空列表就当成功并停止重试，就会出现「交付件 / 整机视图」整批消失、
     * 必须 F5 才出现。失败 / 条件未就绪时不写映射，下次请求还能重试。
     */
    private final ConcurrentHashMap<String, Boolean> selfHealedTenants = new ConcurrentHashMap<>();

    public CapabilityServiceImpl(TenantCapabilityMapper capabilityMapper,
                                 TenantMapper tenantMapper,
                                 IndustryPackLoader packLoader) {
        this.capabilityMapper = capabilityMapper;
        this.tenantMapper = tenantMapper;
        this.packLoader = packLoader;
    }

    @Override
    public List<TenantCapability> listEnabled() {
        String tenantOid = TenantContext.get();
        selfHealIpdCapabilities(tenantOid);
        return capabilityMapper.selectByTenant(tenantOid);
    }

    /**
     * 对已选 IPD 行业的租户补齐遗漏的能力账本行。幂等、只补缺失、不覆盖已有行。
     * 同一租户的并发请求在这里串行：computeIfAbsent 的映射函数返回后，所有线程才一起
     * 去 selectByTenant，保证读到的是补写后的账本。
     */
    private void selfHealIpdCapabilities(String tenantOid) {
        if (tenantOid == null || TenantContext.isPlatform(tenantOid)
                || TenantContext.DEFAULT_TENANT_OID.equals(tenantOid)) {
            return;
        }
        // 返回 null 表示这次不该/没能完成自愈：computeIfAbsent 不会留下映射，下次请求可重试。
        selfHealedTenants.computeIfAbsent(tenantOid, oid -> doSelfHeal(oid) ? Boolean.TRUE : null);
    }

    /** @return  true=已完成检查（含"不是 IPD 租户"这种无需补写的情形）；false=条件未就绪或失败，可重试 */
    private boolean doSelfHeal(String tenantOid) {
        try {
            Tenant tenant = tenantMapper.selectByOid(tenantOid);
            if (tenant == null || !isIpdTenant(tenant)) {
                return false;
            }
            PackSource source = packLoader.find(IPD_PACK_ID);
            if (source == null) {
                log.warn("能力自愈：找不到 IPD 行业包 {}，跳过账本补齐", IPD_PACK_ID);
                return false;
            }
            Object node = source.getCapabilities().get("capabilities");
            if (!(node instanceof List)) {
                return false;
            }
            int added = 0;
            for (Object element : (List<?>) node) {
                if (!(element instanceof Map)) continue;
                Map<?, ?> def = (Map<?, ?>) element;
                String code = def.get("code") == null ? null : String.valueOf(def.get("code"));
                if (code == null || code.isEmpty()) continue;
                if (!PlatformCapabilities.isImplemented(code)) continue;
                if (Boolean.FALSE.equals(def.get("default"))) continue;
                if (capabilityMapper.exists(tenantOid, code) > 0) continue;
                try {
                    TenantCapability row = new TenantCapability();
                    row.setOid(UUID.randomUUID().toString());
                    row.setTenantOid(tenantOid);
                    row.setCapabilityCode(code);
                    row.setCapabilityName(def.get("name") == null ? code : String.valueOf(def.get("name")));
                    row.setEnabled(true);
                    row.setSourcePack(source.getId());
                    row.setNote(def.get("note") == null ? null : String.valueOf(def.get("note")));
                    row.setCreator("system");
                    row.setUpdater("system");
                    LocalDateTime now = LocalDateTime.now();
                    row.setCreatedAt(now);
                    row.setUpdatedAt(now);
                    capabilityMapper.insert(row);
                    added++;
                } catch (Exception e) {
                    log.warn("能力自愈：租户 {} 补写能力 {} 失败 - {}", tenantOid, code, e.getMessage());
                }
            }
            if (added > 0) {
                log.info("能力自愈：租户 {}（IPD）补齐 {} 项能力到账本", tenantOid, added);
            }
            return true;
        } catch (Exception e) {
            log.warn("能力自愈：租户 {} 检查 IPD 行业失败 - {}", tenantOid, e.getMessage());
            return false;
        }
    }

    /**
     * 是否选择了 IPD 变体：devMethodCode=IPD（方法论）/ industryPackCode 指向 smart-hardware-ipd /
     * industryCode=SMART_HARDWARE（该变体的行业码）。三者任一命中即可。
     */
    private boolean isIpdTenant(Tenant tenant) {
        String devMethod = tenant.getDevMethodCode();
        if (devMethod != null && "IPD".equalsIgnoreCase(devMethod.trim())) {
            return true;
        }
        String packCode = tenant.getIndustryPackCode();
        if (packCode != null && packCode.toLowerCase().startsWith("smart-hardware-ipd")) {
            return true;
        }
        String industry = tenant.getIndustryCode();
        return industry != null && "SMART_HARDWARE".equalsIgnoreCase(industry.trim());
    }

    @Override
    public Set<String> enabledCodes() {
        Set<String> codes = new LinkedHashSet<>();
        for (TenantCapability c : listEnabled()) {
            // enabled 是原始 boolean（getter 为 isEnabled，落库默认 true）：
            // 管理员手动关闭的行不算启用 —— 行保留着，读侧要认这个字段
            if (c.getCapabilityCode() != null && c.isEnabled()) {
                codes.add(c.getCapabilityCode());
            }
        }
        return codes;
    }

    @Override
    public boolean has(String capabilityCode) {
        return capabilityCode != null && enabledCodes().contains(capabilityCode);
    }

    @Override
    public void setEnabled(String capabilityCode, boolean enabled) {
        if (capabilityCode == null || capabilityCode.trim().isEmpty()) {
            throw new IllegalArgumentException("能力码不能为空");
        }
        String code = capabilityCode.trim();
        if (!PlatformCapabilities.isImplemented(code)) {
            throw new IllegalArgumentException("平台尚未实现该能力: " + code);
        }
        String tenantOid = TenantContext.get();
        if (tenantOid == null || tenantOid.isEmpty()) {
            throw new IllegalStateException("缺少当前租户上下文");
        }
        String operator = UserContext.get();
        LocalDateTime now = LocalDateTime.now();
        int updated = capabilityMapper.updateEnabled(tenantOid, code, enabled, operator, now);
        if (updated > 0) {
            log.info("能力开关变更: tenant={}, capability={}, enabled={}, by={}", tenantOid, code, enabled, operator);
            return;
        }
        // 账本原先没有这一行：补写
        TenantCapability row = new TenantCapability();
        row.setOid(UUID.randomUUID().toString());
        row.setTenantOid(tenantOid);
        row.setCapabilityCode(code);
        row.setCapabilityName(capabilityNameOf(code));
        row.setEnabled(enabled);
        row.setSourcePack("platform-base@1.0.0");
        row.setNote("管理员在界面显式设置");
        row.setCreator(operator);
        row.setUpdater(operator);
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        capabilityMapper.insert(row);
        log.info("能力开关新增并设置: tenant={}, capability={}, enabled={}, by={}", tenantOid, code, enabled, operator);
    }

    /** 面包屑/管理页展示用的中文名（未登记中文名的能力退回能力码） */
    private String capabilityNameOf(String code) {
        if (CAPABILITY_CONTAINER_PERMISSION.equals(code)) {
            return "容器权限（灰度）";
        }
        return code;
    }

    /** 与 PermissionService 的开关能力码保持同一字面量，避免 base 模块反向依赖 permission 模块 */
    private static final String CAPABILITY_CONTAINER_PERMISSION = "CONTAINER_PERMISSION";
}
