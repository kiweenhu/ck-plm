/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.cad.controller;

import cn.ck.plm.cad.entity.CadIntegrationConfig;
import cn.ck.plm.cad.service.CadIntegrationConfigService;
import cn.ck.plm.iam.dto.ApiResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 「业务配置 → CAD 集成」REST 入口（当前租户一行配置）。 */
@RestController
@RequestMapping("/api/cad-integration-config")
public class CadIntegrationConfigController {

    @Autowired
    private CadIntegrationConfigService service;

    @GetMapping
    public ApiResponse<CadIntegrationConfig> get() {
        try {
            return ApiResponse.ok(service.get());
        } catch (Exception e) {
            return ApiResponse.fail(500, "读取 CAD 集成配置失败: " + e.getMessage());
        }
    }

    @PutMapping
    public ApiResponse<CadIntegrationConfig> save(@RequestBody CadIntegrationConfig config) {
        try {
            return ApiResponse.ok(service.save(config));
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(400, e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "保存 CAD 集成配置失败: " + e.getMessage());
        }
    }
}
