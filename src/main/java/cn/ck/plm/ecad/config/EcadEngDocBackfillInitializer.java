/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu
 */

package cn.ck.plm.ecad.config;

import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.ecad.entity.EcadSchematic;
import cn.ck.plm.ecad.mapper.EcadSchematicMapper;
import cn.ck.plm.ecad.service.impl.EcadEngDocSync;
import cn.ck.plm.ecad.service.impl.EcadSchematicServiceImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * ECAD 原理图 → 工程数据（SCHEMATIC）的启动回填。
 *
 * <p>背景：原理图此前只写 {@code ck_ecad_schematic}，平台侧（交付件、变更、问题、可视化）
 * 在 {@code ck_eng_document} 里看不到对象。新链路已在检出 / 检入 / 上传 / 升版时幂等同步，
 * 但存量原理图（{@code eng_document_oid} 为空）没有触发点，故在启动时对账一次。
 *
 * <p>同时把旧链路留下的名称（Capture 内部设计名，如 {@code SCHEMATIC1}）改成上传文件名
 * （去掉 {@code .DSN}），与 {@code uploadDsn} 的新命名口径保持一致；名称变化会一并同步到镜像。
 *
 * <p>逐行切租户上下文后调用 {@link EcadEngDocSync#sync}：单行失败只记警告，
 * 下一次启动会再试（同步是幂等的，不会产生重复工程数据）。
 * 排在行业包与类型初始化之后运行 —— 工程数据的编号 / 版本 / 生命周期规则要先就位。
 */
@Component
@Order(100)
public class EcadEngDocBackfillInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(EcadEngDocBackfillInitializer.class);

    private final JdbcTemplate jdbcTemplate;
    private final EcadSchematicMapper schematicMapper;
    private final EcadEngDocSync engDocSync;

    public EcadEngDocBackfillInitializer(JdbcTemplate jdbcTemplate,
                                         EcadSchematicMapper schematicMapper,
                                         EcadEngDocSync engDocSync) {
        this.jdbcTemplate = jdbcTemplate;
        this.schematicMapper = schematicMapper;
        this.engDocSync = engDocSync;
    }

    @Override
    public void run(String... args) {
        List<Map<String, Object>> rows;
        try {
            // 走原生 SQL：启动期没有请求上下文，需要拿到全部租户的待处理行。
            // 三类待处理：①还没登记工程数据；②名称还不是 .DSN 文件名（旧链路用的是设计内部名）；
            // ③工程数据编号仍是原理图编号（旧链路把 Cadence 设计名当 PLM 编号抄了过去，
            //   要按类型绑定的编码规则重建 —— 见 EcadEngDocSync#ensureRuleBasedNumber）。
            rows = jdbcTemplate.queryForList(
                    "SELECT s.oid, s.tenant_oid, f.file_name FROM ck_ecad_schematic s "
                            + "LEFT JOIN ck_ecad_schematic_iteration i "
                            + "  ON i.master_oid = s.oid AND i.latest = TRUE AND COALESCE(i.delete_mark, FALSE) = FALSE "
                            + "LEFT JOIN ck_file f ON f.oid = i.ckfile_oid "
                            + "WHERE COALESCE(s.delete_mark, FALSE) = FALSE "
                            + "  AND (s.eng_document_oid IS NULL "
                            + "       OR (f.file_name IS NOT NULL "
                            + "           AND s.number <> regexp_replace(f.file_name, '\\.dsn$', '', 'i') "
                            + "           AND s.name <> regexp_replace(f.file_name, '\\.dsn$', '', 'i')) "
                            + "       OR EXISTS (SELECT 1 FROM ck_eng_document d "
                            + "                  WHERE d.oid = s.eng_document_oid AND d.number = s.number))");
        } catch (Exception e) {
            log.warn("原理图工程数据回填查询失败（表结构可能尚未就绪）: {}", e.getMessage());
            return;
        }
        if (rows.isEmpty()) {
            return;
        }

        String previousTenant = TenantContext.getOrNull();
        int success = 0;
        for (Map<String, Object> row : rows) {
            String oid = String.valueOf(row.get("oid"));
            Object tenant = row.get("tenant_oid");
            TenantContext.set(tenant != null ? String.valueOf(tenant) : TenantContext.PLATFORM_TENANT_OID);
            try {
                EcadSchematic schematic = schematicMapper.selectByOid(oid);
                if (schematic == null) {
                    continue;
                }
                Object fileName = row.get("file_name");
                String expectedName = EcadSchematicServiceImpl.nameFromFileName(
                        fileName != null ? String.valueOf(fileName) : null);
                if (expectedName != null && !expectedName.isBlank()
                        && !expectedName.equals(schematic.getNumber())
                        && !expectedName.equals(schematic.getName())) {
                    schematic.setName(expectedName);
                    schematic.setUpdater("system");
                    schematic.setUpdatedAt(java.time.LocalDateTime.now());
                    schematicMapper.update(schematic);
                    log.info("原理图名称已改为文件名: oid={}, {} -> {}", oid,
                            row.get("file_name"), expectedName);
                }
                engDocSync.sync(schematic,
                        schematic.getUpdater() != null ? schematic.getUpdater() : "system");
                success++;
            } catch (Exception e) {
                log.warn("原理图工程数据回填失败: oid={}, {}", oid, e.getMessage(), e);
            }
        }
        if (previousTenant == null) {
            TenantContext.clear();
        } else {
            TenantContext.set(previousTenant);
        }
        log.info("原理图 → 工程数据回填完成: 待处理={}, 成功={}", rows.size(), success);
    }
}
