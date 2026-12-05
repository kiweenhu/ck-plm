/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.license.controller;

import cn.ck.plm.base.util.UserContext;
import cn.ck.plm.iam.dto.ApiResponse;
import cn.ck.plm.iam.entity.User;
import cn.ck.plm.iam.service.api.NotificationService;
import cn.ck.plm.iam.service.api.UserService;
import cn.ck.plm.license.LicenseException;
import cn.ck.plm.license.entity.LicenseEntitlement;
import cn.ck.plm.license.entity.LicenseSession;
import cn.ck.plm.license.service.api.LicenseService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** License API：管理员验签导入授权；插件申请/续期/释放会话。 */
@RestController
@RequestMapping("/api/license")
public class LicenseController {

    private final LicenseService licenseService;
    private final UserService userService;
    private final NotificationService notificationService;

    public LicenseController(LicenseService licenseService,
                             UserService userService,
                             NotificationService notificationService) {
        this.licenseService = licenseService;
        this.userService = userService;
        this.notificationService = notificationService;
    }

    @PostMapping("/parse")
    public ApiResponse<Map<String, Object>> parse(@RequestBody Map<String, Object> body) {
        ApiResponse<Void> auth = requireAdmin();
        if (auth != null) return ApiResponse.fail(auth.getCode(), auth.getMessage());
        try {
            return ApiResponse.ok(licenseService.parseResponse(str(body.get("licenseKey"))));
        } catch (LicenseException e) {
            return ApiResponse.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "License Key 解析失败: " + e.getMessage());
        }
    }

    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status(
            @RequestParam(value = "productCode", required = false) String productCode) {
        try {
            return ApiResponse.ok(licenseService.status(productCode));
        } catch (LicenseException e) {
            return ApiResponse.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "读取 License 状态失败: " + e.getMessage());
        }
    }

    @GetMapping("/entitlement")
    public ApiResponse<List<LicenseEntitlement>> entitlements() {
        ApiResponse<Void> auth = requireAdmin();
        if (auth != null) return ApiResponse.fail(auth.getCode(), auth.getMessage());
        return ApiResponse.ok(licenseService.listEntitlements());
    }

    /** 管理员导入签名授权：productCode/seatCount/有效期均由 Key 验签后解析。 */
    @PutMapping("/entitlement")
    public ApiResponse<LicenseEntitlement> saveEntitlement(@RequestBody Map<String, Object> body) {
        ApiResponse<Void> auth = requireAdmin();
        if (auth != null) return ApiResponse.fail(auth.getCode(), auth.getMessage());
        try {
            return ApiResponse.ok(licenseService.saveEntitlement(
                    str(body.get("licenseKey")), str(body.get("note"))));
        } catch (LicenseException e) {
            return ApiResponse.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "保存 License 授权失败: " + e.getMessage());
        }
    }

    @GetMapping("/sessions")
    public ApiResponse<List<LicenseSession>> sessions(
            @RequestParam(value = "productCode", required = false) String productCode) {
        ApiResponse<Void> auth = requireAdmin();
        if (auth != null) return ApiResponse.fail(auth.getCode(), auth.getMessage());
        return ApiResponse.ok(licenseService.listActiveSessions(productCode));
    }

    // ==================== 插件 Client ====================

    @PostMapping("/acquire")
    public ApiResponse<Map<String, Object>> acquire(@RequestBody Map<String, Object> body) {
        try {
            return ApiResponse.ok(licenseService.acquire(str(body.get("productCode")),
                    str(body.get("clientId"))));
        } catch (LicenseException e) {
            return ApiResponse.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "申请 License 失败: " + e.getMessage());
        }
    }

    @PostMapping("/renew")
    public ApiResponse<Map<String, Object>> renew(@RequestBody Map<String, Object> body) {
        try {
            return ApiResponse.ok(licenseService.renew(str(body.get("sessionToken"))));
        } catch (LicenseException e) {
            return ApiResponse.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "License 续期失败: " + e.getMessage());
        }
    }

    @PostMapping("/release")
    public ApiResponse<Void> release(@RequestBody Map<String, Object> body) {
        try {
            licenseService.release(str(body.get("sessionToken")));
            return ApiResponse.ok();
        } catch (LicenseException e) {
            return ApiResponse.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "释放 License 失败: " + e.getMessage());
        }
    }

    private ApiResponse<Void> requireAdmin() {
        User user = userService.findByUsername(UserContext.get());
        if (user == null || !notificationService.isAdmin(user.getOid())) {
            return ApiResponse.fail(403, "仅管理员可维护 License 授权");
        }
        return null;
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
