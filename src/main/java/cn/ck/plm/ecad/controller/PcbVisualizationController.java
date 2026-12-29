/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu
 */

package cn.ck.plm.ecad.controller;

import cn.ck.plm.base.util.UserContext;
import cn.ck.plm.ecad.entity.PcbVisualization;
import cn.ck.plm.ecad.service.api.PcbVisualizationService;
import cn.ck.plm.iam.dto.ApiResponse;
import cn.ck.plm.permission.model.Action;
import cn.ck.plm.permission.service.impl.EngDocumentPermissionGuard;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * PCB 布局图检入衍生文件接口：IPC-2581 轻量化 XML 与 BRD PDF 预览的登记与查询。
 *
 * <pre>
 *   POST /api/pcb-visualizations/ipc2581   (multipart: file?, pdf?, engDocumentOid, iterationOid?)
 *   GET  /api/pcb-visualizations/latest?engDocumentOid=xxx
 *   GET  /api/pcb-visualizations/{oid}
 * </pre>
 *
 * <p>产物由 {@code /api/ckfiles/{oid}/stream} 或 {@code /download} 读取；
 * PDF 作为工程数据缩略图源文件（可多页，后端渲染首页为 PNG 缩略图）。
 */
@RestController
@RequestMapping("/api/pcb-visualizations")
public class PcbVisualizationController {

    private final PcbVisualizationService visualizationService;
    private final EngDocumentPermissionGuard engDocGuard;

    public PcbVisualizationController(PcbVisualizationService visualizationService,
                                      EngDocumentPermissionGuard engDocGuard) {
        this.visualizationService = visualizationService;
        this.engDocGuard = engDocGuard;
    }

    /** 上传并登记 IPC-2581 轻量化文件与/或 PDF 预览文件 */
    @PostMapping(value = "/ipc2581", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> registerIpc2581(
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "pdf", required = false) MultipartFile pdf,
            @RequestParam(value = "engDocumentOid", required = false) String engDocumentOid,
            @RequestParam(value = "iterationOid", required = false) String iterationOid) {
        if (engDocumentOid == null || engDocumentOid.trim().isEmpty()) {
            return ApiResponse.fail(400, "缺少 engDocumentOid");
        }
        if (!engDocGuard.canEngDoc(engDocumentOid, Action.EDIT)) {
            return ApiResponse.fail(403, "没有权限对该工程数据执行 EDIT 操作");
        }
        boolean hasIpc = file != null && !file.isEmpty();
        boolean hasPdf = pdf != null && !pdf.isEmpty();
        if (!hasIpc && !hasPdf) {
            return ApiResponse.fail(400, "IPC-2581 与 PDF 至少需要上传一个");
        }
        try {
            PcbVisualization visualization = visualizationService.storeArtifacts(
                    engDocumentOid.trim(), iterationOid, file, pdf, UserContext.get());
            return ApiResponse.ok(toView(visualization));
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(400, e.getMessage());
        } catch (IOException e) {
            return ApiResponse.fail(500, "PCB 衍生文件保存失败: " + e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "登记 PCB 衍生文件失败: " + e.getMessage());
        }
    }

    /** 取某 PCB 布局图最近一次检入的轻量化/预览产物 */
    @GetMapping("/latest")
    public ApiResponse<Map<String, Object>> latest(@RequestParam String engDocumentOid) {
        if (engDocumentOid == null || engDocumentOid.trim().isEmpty()) {
            return ApiResponse.fail(400, "缺少 engDocumentOid");
        }
        if (!engDocGuard.canEngDoc(engDocumentOid, Action.READ)) {
            return ApiResponse.fail(403, "没有权限查看该工程数据的 PCB 衍生文件");
        }
        PcbVisualization visualization =
                visualizationService.getLatestByEngDocument(engDocumentOid.trim());
        if (visualization == null) {
            return ApiResponse.fail(404, "该 PCB 布局图还没有 IPC-2581/PDF 衍生文件");
        }
        return ApiResponse.ok(toView(visualization));
    }

    /** 按 oid 取轻量化记录 */
    @GetMapping("/{oid}")
    public ApiResponse<Map<String, Object>> get(@PathVariable String oid) {
        PcbVisualization visualization = visualizationService.getByOid(oid);
        if (visualization == null) {
            return ApiResponse.fail(404, "记录不存在");
        }
        if (!engDocGuard.canEngDoc(visualization.getEngDocumentOid(), Action.READ)) {
            return ApiResponse.fail(403, "没有权限查看该工程数据的 PCB 衍生文件");
        }
        return ApiResponse.ok(toView(visualization));
    }

    private Map<String, Object> toView(PcbVisualization visualization) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("oid", visualization.getOid());
        result.put("engDocumentOid", visualization.getEngDocumentOid());
        result.put("iterationOid", visualization.getIterationOid());
        result.put("format", visualization.getFormat());
        result.put("status", visualization.getStatus());
        result.put("ckfileOid", visualization.getFileCkfileOid());
        result.put("pdfCkfileOid", visualization.getPdfCkfileOid());
        result.put("fileName", visualization.getFileName());
        result.put("fileSize", visualization.getFileSize());
        result.put("url", visualization.getFileCkfileOid() == null ? null
                : "/api/ckfiles/" + visualization.getFileCkfileOid() + "/stream");
        result.put("downloadUrl", visualization.getFileCkfileOid() == null ? null
                : "/api/ckfiles/" + visualization.getFileCkfileOid() + "/download");
        result.put("pdfUrl", visualization.getPdfCkfileOid() == null ? null
                : "/api/ckfiles/" + visualization.getPdfCkfileOid() + "/stream");
        result.put("pdfDownloadUrl", visualization.getPdfCkfileOid() == null ? null
                : "/api/ckfiles/" + visualization.getPdfCkfileOid() + "/download");
        result.put("generatorVersion", visualization.getGeneratorVersion());
        result.put("errorMessage", visualization.getErrorMessage());
        result.put("creator", visualization.getCreator());
        result.put("createdAt", visualization.getCreatedAt());
        return result;
    }
}
