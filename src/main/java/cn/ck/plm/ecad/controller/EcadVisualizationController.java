/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu
 */

package cn.ck.plm.ecad.controller;

import cn.ck.plm.ecad.entity.EcadVisualization;
import cn.ck.plm.ecad.entity.EcadVisualizationPage;
import cn.ck.plm.ecad.service.api.EcadVisualizationService;
import cn.ck.plm.iam.dto.ApiResponse;
import cn.ck.plm.permission.model.Action;
import cn.ck.plm.permission.service.impl.EngDocumentPermissionGuard;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 原理图在线浏览接口：返回某次检入的 HTML 页清单。
 *
 * <pre>
 *   GET /api/ecad-visualizations/latest?schematicOid=xxx
 *   GET /api/ecad-visualizations/{oid}
 * </pre>
 *
 * <p>每页带 {@code url}，前端可直接用 iframe 打开
 * {@code /api/ckfiles/{oid}/stream} 内联浏览；页序与 DSN 页序一致。
 */
@RestController
@RequestMapping("/api/ecad-visualizations")
public class EcadVisualizationController {

    private final EcadVisualizationService visualizationService;
    private final EngDocumentPermissionGuard engDocGuard;

    public EcadVisualizationController(EcadVisualizationService visualizationService,
                                       EngDocumentPermissionGuard engDocGuard) {
        this.visualizationService = visualizationService;
        this.engDocGuard = engDocGuard;
    }

    /** 取某原理图最近一次检入的浏览产物 */
    @GetMapping("/latest")
    public ApiResponse<Map<String, Object>> latest(@RequestParam String schematicOid) {
        if (schematicOid == null || schematicOid.isBlank()) {
            return ApiResponse.fail(400, "缺少 schematicOid");
        }
        if (!engDocGuard.canSchematic(schematicOid, Action.READ)) {
            return ApiResponse.fail(403, "没有权限查看该原理图的在线浏览产物");
        }
        EcadVisualization visualization = visualizationService.getLatestBySchematic(schematicOid);
        if (visualization == null) {
            return ApiResponse.fail(404, "该原理图还没有在线浏览产物");
        }
        return ApiResponse.ok(toView(visualization));
    }

    /** 按 oid 取浏览产物 */
    @GetMapping("/{oid}")
    public ApiResponse<Map<String, Object>> get(@PathVariable String oid) {
        EcadVisualization visualization = visualizationService.getByOid(oid);
        if (visualization == null) {
            return ApiResponse.fail(404, "记录不存在");
        }
        if (!engDocGuard.canSchematic(visualization.getSchematicOid(), Action.READ)) {
            return ApiResponse.fail(403, "没有权限查看该原理图的在线浏览产物");
        }
        return ApiResponse.ok(toView(visualization));
    }

    private Map<String, Object> toView(EcadVisualization visualization) {
        List<EcadVisualizationPage> pages =
                visualizationService.listPages(visualization.getOid());

        List<Map<String, Object>> pageViews = new ArrayList<>();
        for (EcadVisualizationPage page : pages) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("index", page.getSheetIndex());
            view.put("name", page.getSheetName());
            view.put("ckfileOid", page.getCkfileOid());
            view.put("fileName", page.getFileName());
            view.put("fileSize", page.getFileSize());
            view.put("url", "/api/ckfiles/" + page.getCkfileOid() + "/stream");
            pageViews.add(view);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("oid", visualization.getOid());
        result.put("schematicOid", visualization.getSchematicOid());
        result.put("iterationOid", visualization.getIterationOid());
        result.put("status", visualization.getStatus());
        result.put("sheetCount", visualization.getSheetCount());
        result.put("entryCkfileOid", visualization.getEntryCkfileOid());
        result.put("entryUrl", visualization.getEntryCkfileOid() == null ? null
                : "/api/ckfiles/" + visualization.getEntryCkfileOid() + "/stream");
        result.put("generatorVersion", visualization.getGeneratorVersion());
        result.put("errorMessage", visualization.getErrorMessage());
        result.put("pages", pageViews);
        return result;
    }
}
