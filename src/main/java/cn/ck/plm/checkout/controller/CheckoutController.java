/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 */
package cn.ck.plm.checkout.controller;

import cn.ck.plm.base.util.UserContext;
import cn.ck.plm.checkout.dto.CheckoutVO;
import cn.ck.plm.checkout.service.api.CheckoutService;
import cn.ck.plm.checkout.service.impl.CheckinWithBomServiceImpl;
import cn.ck.plm.checkout.service.impl.CheckoutOperationServiceImpl;
import cn.ck.plm.checkout.service.impl.CheckoutPackageServiceImpl;
import cn.ck.plm.checkout.service.impl.PcbCheckinServiceImpl;
import cn.ck.plm.iam.dto.ApiResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * 检出 API —— 统一入口，支持查询和操作。
 */
@RestController
@RequestMapping("/api/checkout")
public class CheckoutController {

    private static final Logger log = LoggerFactory.getLogger(CheckoutController.class);

    private final CheckoutService checkoutService;
    private final CheckoutOperationServiceImpl operationService;
    private final CheckoutPackageServiceImpl packageService;
    private final CheckinWithBomServiceImpl checkinWithBomService;
    private final PcbCheckinServiceImpl pcbCheckinService;

    public CheckoutController(CheckoutService checkoutService,
                              CheckoutOperationServiceImpl operationService,
                              CheckoutPackageServiceImpl packageService,
                              CheckinWithBomServiceImpl checkinWithBomService,
                              PcbCheckinServiceImpl pcbCheckinService) {
        this.checkoutService = checkoutService;
        this.operationService = operationService;
        this.packageService = packageService;
        this.checkinWithBomService = checkinWithBomService;
        this.pcbCheckinService = pcbCheckinService;
    }

    /** 我的检出列表 */
    @GetMapping("/mine")
    public ApiResponse<List<CheckoutVO>> myCheckouts() {
        String user = UserContext.get();
        return ApiResponse.ok(checkoutService.findMyCheckouts(user));
    }

    /**
     * 执行检出操作（通用入口，按 entityType 路由到对应 Provider）。
     *
     * <pre>
     * POST /api/checkout/checkout
     * { "entityType": "DOCUMENT", "entityOid": "uuid", "comment": "修改原因" }
     * </pre>
     */
    @PostMapping("/checkout")
    public ApiResponse<Void> doCheckout(@RequestBody Map<String, Object> body) {
        try {
            String entityType = (String) body.get("entityType");
            String entityOid = (String) body.get("entityOid");
            String comment = body.get("comment") != null ? body.get("comment").toString() : "";
            String user = UserContext.get();

            if (entityType == null || entityOid == null) {
                return ApiResponse.fail(400, "entityType 和 entityOid 不能为空");
            }
            operationService.checkout(entityType, entityOid, comment, user);
            return ApiResponse.ok();
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(404, e.getMessage());
        } catch (IllegalStateException e) {
            return ApiResponse.fail(409, e.getMessage());
        } catch (Exception e) {
            log.error("检出失败: body={}", body, e);
            return ApiResponse.fail(500, "检出失败: " + e.getMessage());
        }
    }

    /**
     * 检入（解除检出锁定，将检出的工作副本保存为新的正式版本）。
     *
     * <pre>
     * POST /api/checkout/checkin
     * { "entityType": "PART", "entityOid": "uuid" }
     * </pre>
     */
    @PostMapping("/checkin")
    public ApiResponse<Void> doCheckin(@RequestBody Map<String, Object> body) {
        try {
            String entityType = (String) body.get("entityType");
            String entityOid = (String) body.get("entityOid");
            String user = UserContext.get();

            if (entityType == null || entityOid == null) {
                return ApiResponse.fail(400, "entityType 和 entityOid 不能为空");
            }
            operationService.checkin(entityType, entityOid, user);
            return ApiResponse.ok();
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(404, e.getMessage());
        } catch (IllegalStateException e) {
            return ApiResponse.fail(409, e.getMessage());
        } catch (Exception e) {
            log.error("检入失败: body={}", body, e);
            return ApiResponse.fail(500, "检入失败: " + e.getMessage());
        }
    }

    /**
     * ECAD 原理图检入事务：释放锁、保存 PDF 缩略图并同步 BOM/Part。
     *
     * <pre>
     * POST /api/checkout/checkin-with-bom  (multipart/form-data)
     * entityType=ECAD_SCHEMATIC
     * entityOid=uuid
     * bom=[{"reference":"C1","quantity":1,"partNumber":"PN-1"}]
     * pdf=@file
     * html=@sheet-001.html (可重复，每页一个)
     * htmlManifest=[{"index":1,"name":"Sheet-01","fileName":"sheet-001.html"}]
     * folderOid=uuid (optional)
     * folderName=string (optional)
     * </pre>
     */
    @PostMapping(value = "/checkin-with-bom", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> checkinWithBom(
            @RequestParam("entityType") String entityType,
            @RequestParam("entityOid") String entityOid,
            @RequestParam("bom") String bomJson,
            @RequestParam("pdf") MultipartFile pdf,
            @RequestParam(value = "html", required = false) MultipartFile[] htmlPages,
            @RequestParam(value = "htmlManifest", required = false) String htmlManifest,
            @RequestParam(value = "folderOid", required = false) String folderOid,
            @RequestParam(value = "folderName", required = false) String folderName) {
        try {
            return ApiResponse.ok(checkinWithBomService.checkinWithBom(
                    entityType, entityOid, bomJson, pdf,
                    htmlPages == null ? java.util.Collections.emptyList()
                            : java.util.Arrays.asList(htmlPages),
                    htmlManifest, folderOid, folderName, UserContext.get()));
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(400, e.getMessage());
        } catch (IllegalStateException e) {
            return ApiResponse.fail(409, e.getMessage());
        } catch (IOException e) {
            log.error("检入并同步 BOM 失败: oid={}", entityOid, e);
            return ApiResponse.fail(500, "检入并同步 BOM 失败: " + e.getMessage());
        } catch (Exception e) {
            log.error("检入并同步 BOM 失败: oid={}", entityOid, e);
            return ApiResponse.fail(500, "检入并同步 BOM 失败: " + e.getMessage());
        }
    }

    /**
     * PCB 布局图原子检入事务（创建/绑定主文件 + 登记 IPC-2581/PDF + PCBA 关联 + 检入解锁）。
     *
     * <pre>
     * POST /api/checkout/pcb-checkin  (multipart/form-data)
     * engDocumentOid=uuid        (空 = 首次检入，直接创建 PCB_LAYOUT 与 A.1)
     * name=xxx                   (首次检入的 PCB 名称/设计名)
     * containerOid=uuid / containerType / stageOid=uuid / folderOid=uuid  (首次检入归属)
     * cadName / cadType / cadTool
     * pcbaOid=uuid               (可选，建立 PCB_LAYOUT↔PCBA 关联)
     * brd=@file                  (必填 .brd 主文件)
     * ipc=@file                  (可选 IPC-2581 XML)
     * pdf=@file                  (可选 PDF 预览)
     * </pre>
     */
    @PostMapping(value = "/pcb-checkin", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> pcbCheckin(
            @RequestParam(value = "engDocumentOid", required = false) String engDocumentOid,
            @RequestParam(value = "name", required = false) String name,
            @RequestParam(value = "description", required = false) String description,
            @RequestParam(value = "containerOid", required = false) String containerOid,
            @RequestParam(value = "containerType", required = false) String containerType,
            @RequestParam(value = "stageOid", required = false) String stageOid,
            @RequestParam(value = "folderOid", required = false) String folderOid,
            @RequestParam(value = "cadName", required = false) String cadName,
            @RequestParam(value = "cadType", required = false) String cadType,
            @RequestParam(value = "cadTool", required = false) String cadTool,
            @RequestParam(value = "pcbaOid", required = false) String pcbaOid,
            @RequestParam("brd") MultipartFile brd,
            @RequestParam(value = "ipc", required = false) MultipartFile ipc,
            @RequestParam(value = "pdf", required = false) MultipartFile pdf) {
        try {
            return ApiResponse.ok(pcbCheckinService.checkinPcb(
                    engDocumentOid, name, description,
                    containerOid, containerType, stageOid, folderOid,
                    cadName, cadType, cadTool, pcbaOid,
                    brd, ipc, pdf, UserContext.get()));
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(400, e.getMessage());
        } catch (IllegalStateException e) {
            return ApiResponse.fail(409, e.getMessage());
        } catch (IOException e) {
            log.error("PCB 检入失败: engDocumentOid={}, name={}", engDocumentOid, name, e);
            return ApiResponse.fail(500, "PCB 检入失败: " + e.getMessage());
        } catch (Exception e) {
            log.error("PCB 检入失败: engDocumentOid={}, name={}", engDocumentOid, name, e);
            return ApiResponse.fail(500, "PCB 检入失败: " + e.getMessage());
        }
    }

    /**
     * 取消检出（撤销检出，不保留修改）。
     *
     * <pre>
     * POST /api/checkout/undo-checkout
     * { "entityType": "DOCUMENT", "entityOid": "uuid" }
     * </pre>
     */
    @PostMapping("/undo-checkout")
    public ApiResponse<Void> undoCheckout(@RequestBody Map<String, Object> body) {
        try {
            String entityType = (String) body.get("entityType");
            String entityOid = (String) body.get("entityOid");
            String user = UserContext.get();

            if (entityType == null || entityOid == null) {
                return ApiResponse.fail(400, "entityType 和 entityOid 不能为空");
            }
            operationService.undoCheckout(entityType, entityOid, user);
            return ApiResponse.ok();
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(404, e.getMessage());
        } catch (IllegalStateException e) {
            return ApiResponse.fail(409, e.getMessage());
        } catch (Exception e) {
            log.error("取消检出失败: body={}", body, e);
            return ApiResponse.fail(500, "取消检出失败: " + e.getMessage());
        }
    }

    /**
     * 按插件传来的 ckfile oid 清单打包数模源文件（STORE zip + manifest.json）。
     *
     * <pre>
     * POST /api/checkout/package-by-oids
     * { "oids": ["ckfileOid1", "ckfileOid2"] }
     * </pre>
     */
    @PostMapping("/package-by-oids")
    public ResponseEntity<StreamingResponseBody> packageByOids(@RequestBody Map<String, Object> body) {
        try {
            @SuppressWarnings("unchecked")
            List<String> oids = (List<String>) body.get("oids");
            CheckoutPackageServiceImpl.PackagePlan plan = packageService.preparePackage(oids);
            if (plan == null) {
                return ResponseEntity.notFound().build();
            }
            StreamingResponseBody stream = out -> {
                try {
                    packageService.writePackage(plan, out);
                } catch (IOException e) {
                    log.error("流式打包更新清单失败: oids={}", oids, e);
                    throw e;
                }
            };
            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename=\"cad-update.zip\"");
            if (plan.getTotalSize() > 0) {
                builder.contentLength(plan.getTotalSize());
            }
            return builder.body(stream);
        } catch (Exception e) {
            log.error("打包更新清单失败: body={}", body, e);
            return ResponseEntity.internalServerError().build();
        }
    }
}
