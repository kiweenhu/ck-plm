/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 */
package cn.ck.plm.checkout.service.impl;

import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.softtype.entity.TypeDefinition;
import cn.ck.plm.softtype.mapper.TypeDefinitionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 检出对象类型显示名解析器。
 *
 * <p>列表里的「类型」应展示对象实际软类型（如 {@code SCHEMATIC} → 原理图、
 * {@code THREE_D} → 三维数模、{@code ELECTRONIC} → 电子元器件），
 * 而不是各 Provider 的根类型名（工程数据 / 部件 / 文档）。
 * 类型定义按租户隔离，需用对象自己的 {@code tenantOid} 查询；
 * 查不到（未配置软类型 / 类型已删除）时回落到 Provider 的根类型名。
 */
@Component
public class CheckoutTypeNameResolver {

    private static final Logger log = LoggerFactory.getLogger(CheckoutTypeNameResolver.class);

    private final TypeDefinitionMapper typeDefinitionMapper;

    public CheckoutTypeNameResolver(TypeDefinitionMapper typeDefinitionMapper) {
        this.typeDefinitionMapper = typeDefinitionMapper;
    }

    public String resolve(String typeDefinitionCode, String tenantOid, String fallbackName) {
        if (typeDefinitionCode == null || typeDefinitionCode.isBlank()) {
            return fallbackName;
        }
        // 部分实体 Mapper 未把 tenant_oid 映射进实体（如 ck_part），此时对象本身就在当前租户上下文中
        String effectiveTenantOid = tenantOid;
        if (effectiveTenantOid == null || effectiveTenantOid.isBlank()) {
            effectiveTenantOid = TenantContext.getOrNull();
        }
        if (effectiveTenantOid == null || effectiveTenantOid.isBlank()) {
            effectiveTenantOid = TenantContext.get();
        }
        try {
            TypeDefinition td = typeDefinitionMapper.selectByCode(typeDefinitionCode, effectiveTenantOid, null);
            if (td != null && td.getName() != null && !td.getName().isBlank()) {
                return td.getName();
            }
        } catch (Exception e) {
            log.warn("解析类型显示名失败[code={}, tenantOid={}]: {}", typeDefinitionCode, effectiveTenantOid, e.getMessage());
        }
        return fallbackName;
    }
}
