/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.web;

import cn.ck.plm.permission.annotation.RequirePermission;
import cn.ck.plm.permission.model.Action;
import cn.ck.plm.permission.service.api.PermissionService;
import cn.ck.plm.softtype.service.api.SoftTypeInstanceService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 权限拦截器 —— 统一处理 Controller 上的 {@link RequirePermission} 声明。
 *
 * <p>校验顺序：灰度开关（关闭直接放行）→ 系统身份/管理员豁免 → hosts 名单过滤 →
 * 容器目标或对象目标校验 → 可选的目标容器校验。
 *
 * <p>拒绝时返回 HTTP 403 + 统一 JSON 包装 {@code {"code":403,"message":"...","data":null}}。
 */
@Component
public class PermissionInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(PermissionInterceptor.class);

    private final PermissionService permissionService;
    private final SoftTypeInstanceService softTypeInstanceService;
    private final ObjectMapper objectMapper;

    public PermissionInterceptor(PermissionService permissionService,
                                 SoftTypeInstanceService softTypeInstanceService,
                                 ObjectMapper objectMapper) {
        this.permissionService = permissionService;
        this.softTypeInstanceService = softTypeInstanceService;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                             Object handler) throws Exception {
        if (!(handler instanceof HandlerMethod)) {
            return true;
        }
        HandlerMethod handlerMethod = (HandlerMethod) handler;
        RequirePermission ann = AnnotatedElementUtils.findMergedAnnotation(
                handlerMethod.getMethod(), RequirePermission.class);
        if (ann == null) {
            ann = AnnotatedElementUtils.findMergedAnnotation(
                    handlerMethod.getBeanType(), RequirePermission.class);
        }
        if (ann == null) {
            return true;
        }
        // 灰度开关关闭：保持旧行为
        if (!permissionService.isContainerPermissionEnabled()) {
            return true;
        }
        if (permissionService.isSystemPrincipal()) {
            return true;
        }

        String userOid = permissionService.currentUserOid();
        if (userOid == null) {
            return deny(response, "无法识别当前用户，无权执行该操作");
        }
        if (permissionService.isAdmin(userOid)) {
            return true;
        }

        Map<String, String> pathVars = pathVariables(request);
        Map<String, Object> body = parseJsonBody(request);

        // 宿主码（软类型统一入口的 typeDefinitionCode → root_type_code）
        String hostCode = resolveHostCode(request, body);
        if (ann.hosts().length > 0 && hostCode != null) {
            boolean allowedHost = Arrays.stream(ann.hosts())
                    .anyMatch(h -> h != null && h.equalsIgnoreCase(hostCode));
            if (!allowedHost) {
                return true;
            }
        }

        if (ann.containerTarget()) {
            String containerOid = firstValue(request, body, pathVars, "containerOid");
            if (isBlank(containerOid)) {
                containerOid = firstValue(request, body, pathVars, "parentOid");
            }
            if (isBlank(containerOid)) {
                return deny(response, "缺少目标容器，仅管理员可执行该操作");
            }
            String objectTypeCode = firstValue(request, body, pathVars, "typeDefinitionCode");
            boolean allowed = isBlank(objectTypeCode)
                    ? permissionService.canOnContainer(userOid, containerOid, ann.action())
                    : permissionService.canOnContainer(userOid, containerOid, objectTypeCode, ann.action());
            if (!allowed) {
                return deny(response, denyMessage(ann.action(), "目标容器"));
            }
            return true;
        }

        // 对象目标
        String objectOid = firstValue(request, body, pathVars, "oid");
        if (isBlank(objectOid)) {
            objectOid = firstValue(request, body, pathVars, "entityOid");
        }
        if (isBlank(objectOid)) {
            return deny(response, "无法确定目标对象，仅管理员可执行该操作");
        }
        String objectType = ann.objectType();
        if (isBlank(objectType)) {
            objectType = hostCode;
        }
        if (isBlank(objectType)) {
            objectType = firstValue(request, body, pathVars, "entityType");
        }
        if (isBlank(objectType)) {
            objectType = firstValue(request, body, pathVars, "typeDefinitionCode");
        }
        if (!permissionService.can(userOid, objectOid, objectType, ann.action())) {
            return deny(response, denyMessage(ann.action(), "该对象"));
        }

        if (ann.checkTargetContainer()) {
            String targetContainer = firstValue(request, body, pathVars, "containerOid");
            if (!isBlank(targetContainer)
                    && !permissionService.canOnContainer(userOid, targetContainer, Action.CREATE)) {
                return deny(response, "无权移动到目标容器");
            }
        }
        return true;
    }

    private String denyMessage(Action action, String target) {
        String act = action == null ? "操作" : action.name();
        return "没有权限对" + target + "执行 " + act + " 操作";
    }

    private boolean deny(HttpServletResponse response, String message) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("code", 403);
        payload.put("message", message);
        payload.put("data", null);
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(payload));
        return false;
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> pathVariables(HttpServletRequest request) {
        Object attr = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (attr instanceof Map) {
            Map<String, String> result = new LinkedHashMap<>();
            ((Map<?, ?>) attr).forEach((k, v) -> {
                if (k != null && v != null) {
                    result.put(String.valueOf(k), String.valueOf(v));
                }
            });
            return result;
        }
        return Map.of();
    }

    private Map<String, Object> parseJsonBody(HttpServletRequest request) {
        if (!(request instanceof CachedBodyHttpServletRequest)) {
            return Map.of();
        }
        byte[] cached = ((CachedBodyHttpServletRequest) request).getCachedBody();
        if (cached == null || cached.length == 0) {
            return Map.of();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(cached,
                    new TypeReference<Map<String, Object>>() { });
            return parsed == null ? Map.of() : parsed;
        } catch (Exception e) {
            // body 不是合法 JSON（例如空对象节点）：不阻断，交给 Controller 自己报 400
            return Map.of();
        }
    }

    private String resolveHostCode(HttpServletRequest request, Map<String, Object> body) {
        String typeCode = firstValue(request, body, null, "typeDefinitionCode");
        if (isBlank(typeCode)) {
            return null;
        }
        try {
            String host = softTypeInstanceService.resolveHost(typeCode);
            return isBlank(host) ? null : host.trim().toUpperCase();
        } catch (Exception e) {
            log.debug("解析软类型宿主失败（忽略）: type={}, err={}", typeCode, e.getMessage());
            return null;
        }
    }

    private String firstValue(HttpServletRequest request, Map<String, Object> body,
                              Map<String, String> pathVars, String key) {
        if (pathVars != null) {
            String pathValue = pathVars.get(key);
            if (!isBlank(pathValue)) {
                return pathValue.trim();
            }
        }
        if (body != null) {
            Object bodyValue = body.get(key);
            if (bodyValue != null && !String.valueOf(bodyValue).trim().isEmpty()) {
                return String.valueOf(bodyValue).trim();
            }
        }
        String param = request.getParameter(key);
        if (!isBlank(param)) {
            return param.trim();
        }
        return null;
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
