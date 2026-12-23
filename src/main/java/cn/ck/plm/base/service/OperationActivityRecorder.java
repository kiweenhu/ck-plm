/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.base.service;

import cn.ck.plm.base.entity.UserActivity;
import cn.ck.plm.base.mapper.UserActivityMapper;
import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.base.util.UserContext;
import cn.ck.plm.softtype.entity.TypeDefinition;
import cn.ck.plm.softtype.mapper.TypeDefinitionMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * 业务操作日志记录器 —— 往 {@code ck_user_activity} 写 {@code OPERATION} 记录。
 *
 * <p>用于补齐各业务写入口（创建 / 更新 / 重命名 / 移动 / 删除 / 状态流转等）的操作日志：
 * 「最近操作」卡片和「操作日志」页都读这张表，缺少写入时这两处就看不到创建、更新等动作，
 * 也看不到具体编码。日志写入失败只告警、不影响业务本身。
 *
 * <p>目标名统一拼成「编码 名称」（如 {@code PART-202612-0086 8MHz}），
 * 缺编码回退 {@code code / identifier}，都缺时回退 oid 或调用方传入的兜底名。
 */
@Component
public class OperationActivityRecorder {

    private static final Logger log = LoggerFactory.getLogger(OperationActivityRecorder.class);

    private static final int TARGET_NAME_MAX = 255;

    private final UserActivityMapper activityMapper;
    private final TypeDefinitionMapper typeDefinitionMapper;
    private final ObjectMapper objectMapper;

    public OperationActivityRecorder(UserActivityMapper activityMapper,
                                     TypeDefinitionMapper typeDefinitionMapper,
                                     ObjectMapper objectMapper) {
        this.activityMapper = activityMapper;
        this.typeDefinitionMapper = typeDefinitionMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * 记录一次成功的业务操作。
     *
     * @param actionDesc 动作描述（如「创建零组件」「更新工程数据」）
     * @param targetName 目标名称（编码 + 名称）
     * @param targetType 目标类型中文名（如「电子元器件」「产品系列」）
     * @param targetPath 目标所在界面路径（如「/part」）
     */
    public void record(String actionDesc, String targetName, String targetType, String targetPath) {
        try {
            String user = UserContext.get();
            UserActivity activity = new UserActivity();
            activity.setOid(UUID.randomUUID().toString());
            activity.setUserOid(user);
            activity.setActivityType("OPERATION");
            activity.setActionDesc(actionDesc);
            activity.setTargetName(truncate(blankToNull(targetName), TARGET_NAME_MAX));
            activity.setTargetType(targetType);
            activity.setTargetPath(targetPath);
            activity.setResult("SUCCESS");
            activity.setCreator(user);
            activity.setUpdater(user);
            String tenantOid = TenantContext.getOrNull();
            activity.setTenantOid(tenantOid != null ? tenantOid : TenantContext.get());
            activityMapper.insert(activity);
        } catch (Exception e) {
            log.warn("记录操作日志失败[{} / {}]: {}", actionDesc, targetName, e.getMessage());
        }
    }

    /**
     * 从实体 / Map 中提取「编码 名称」并记录操作日志。
     */
    public void recordEntity(String actionDesc, String targetType, String targetPath, Object entity) {
        record(actionDesc, targetNameOf(entity, null), targetType, targetPath);
    }

    /**
     * 按软类型编码解析类型显示名并记录操作日志。
     *
     * @param typeDefinitionCode 软类型编码（如 ELECTRONIC / SCHEMATIC），为空时用兜底类型名
     * @param fallbackTypeName   解析不到类型显示名时的兜底中文名（如「零组件」）
     */
    public void recordTyped(String actionDesc, String typeDefinitionCode, String fallbackTypeName,
                            String targetPath, Object entity) {
        String targetType = resolveTypeName(typeDefinitionCode, fallbackTypeName);
        recordEntity(actionDesc, targetType, targetPath, entity);
    }

    /**
     * 解析软类型的显示名（如 ELECTRONIC → 电子元器件），失败时返回兜底名。
     */
    public String resolveTypeName(String typeDefinitionCode, String fallbackTypeName) {
        if (typeDefinitionCode == null || typeDefinitionCode.trim().isEmpty()) {
            return fallbackTypeName;
        }
        try {
            String tenantOid = TenantContext.getOrNull();
            if (tenantOid == null || tenantOid.trim().isEmpty()) {
                tenantOid = TenantContext.get();
            }
            TypeDefinition type = typeDefinitionMapper.selectByCode(
                    typeDefinitionCode.trim(), tenantOid, null);
            if (type != null && type.getName() != null && !type.getName().trim().isEmpty()) {
                return type.getName();
            }
        } catch (Exception e) {
            log.warn("解析操作日志类型名失败[type={}]: {}", typeDefinitionCode, e.getMessage());
        }
        return fallbackTypeName;
    }

    /**
     * 从实体 / Map 中提取目标名：编码 + 名称（编码依次取 number / code / identifier，再回退 oid / 兜底）。
     */
    public String targetNameOf(Object entity, String fallbackName) {
        Map<String, Object> map = asMap(entity);
        if (map != null) {
            String code = firstText(map.get("number"), map.get("code"), map.get("identifier"));
            String name = firstText(map.get("name"));
            if (code != null && name != null) {
                return code + " " + name;
            }
            if (code != null) {
                return code;
            }
            if (name != null) {
                return name;
            }
            String oid = firstText(map.get("oid"));
            if (oid != null) {
                return oid;
            }
        }
        return fallbackName;
    }

    private Map<String, Object> asMap(Object entity) {
        if (entity == null) {
            return null;
        }
        if (entity instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) entity;
            return map;
        }
        try {
            return objectMapper.convertValue(entity, new TypeReference<Map<String, Object>>() { });
        } catch (Exception e) {
            log.debug("操作日志目标解析失败: {}", e.getMessage());
            return null;
        }
    }

    private static String firstText(Object... values) {
        for (Object value : values) {
            if (value != null) {
                String text = value.toString().trim();
                if (!text.isEmpty()) {
                    return text;
                }
            }
        }
        return null;
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }
}
