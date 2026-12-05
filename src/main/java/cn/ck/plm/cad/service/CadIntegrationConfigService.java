/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.cad.service;

import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.base.util.UserContext;
import cn.ck.plm.cad.entity.CadIntegrationConfig;
import cn.ck.plm.cad.mapper.CadIntegrationConfigMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

/** CAD 集成配置读写：未配置返回默认口径，保存时一租户一行 upsert。 */
@Service
public class CadIntegrationConfigService {

    private static final Logger log = LoggerFactory.getLogger(CadIntegrationConfigService.class);

    @Autowired
    private CadIntegrationConfigMapper mapper;

    public CadIntegrationConfig get() {
        CadIntegrationConfig existing = mapper.selectByTenant(TenantContext.get());
        return existing != null ? existing : CadIntegrationConfig.defaults();
    }

    @Transactional
    public CadIntegrationConfig save(CadIntegrationConfig input) {
        if (input == null) {
            throw new IllegalArgumentException("缺少配置内容");
        }
        if (input.getAutoBuildBom() == null) {
            input.setAutoBuildBom(Boolean.FALSE);
        }
        String mappings = input.getAttributeMappings();
        if (mappings == null || mappings.trim().isEmpty()) {
            mappings = "[]";
        }
        input.setAttributeMappings(mappings.trim());

        String tenant = TenantContext.get();
        String user = UserContext.get();
        LocalDateTime now = LocalDateTime.now();
        CadIntegrationConfig existing = mapper.selectByTenant(tenant);
        if (existing != null) {
            input.setOid(existing.getOid());
            input.setTenantOid(existing.getTenantOid());
            input.setUpdater(user);
            input.setUpdatedAt(now);
            mapper.update(input);
            log.info("CAD 集成配置已更新: tenant={} autoBuildBom={}", tenant, input.getAutoBuildBom());
        } else {
            input.setOid(UUID.randomUUID().toString());
            input.setTenantOid(tenant);
            input.setCreator(user);
            input.setCreatedAt(now);
            input.setUpdater(user);
            input.setUpdatedAt(now);
            mapper.insert(input);
            log.info("CAD 集成配置已创建: tenant={} autoBuildBom={}", tenant, input.getAutoBuildBom());
        }
        return mapper.selectByTenant(tenant);
    }
}
