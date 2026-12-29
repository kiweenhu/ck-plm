/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.document.controller;

import cn.ck.plm.base.service.OperationActivityRecorder;
import cn.ck.plm.cls.service.api.ClsIbaDataService;
import cn.ck.plm.cls.service.impl.ClsIbaDataSupport;
import cn.ck.plm.document.dto.DocumentVO;
import cn.ck.plm.document.entity.Document;
import cn.ck.plm.document.entity.DocumentIteration;
import cn.ck.plm.document.service.api.DocumentService;
import cn.ck.plm.iam.dto.ApiResponse;
import cn.ck.plm.permission.annotation.RequirePermission;
import cn.ck.plm.permission.model.Action;
import cn.ck.plm.permission.service.api.PermissionService;
import cn.ck.plm.softtype.dto.SoftTypeInstanceResult;
import cn.ck.plm.softtype.service.api.IBADataService;
import cn.ck.plm.softtype.service.api.SoftTypeInstanceService;
import cn.ck.plm.softtype.service.impl.IbaDataSupport;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Document 文档 REST API 控制器。
 */
@RestController
@RequestMapping("/api/documents")
public class DocumentController {

    private static final String IBA_ENTITY_TYPE = "DOCUMENT";

    private final DocumentService documentService;
    private final IBADataService ibaDataService;
    private final ClsIbaDataService clsIbaDataService;
    private final IbaDataSupport ibaDataSupport;
    private final ClsIbaDataSupport clsIbaDataSupport;
    private final ObjectMapper objectMapper;
    private final SoftTypeInstanceService softTypeInstanceService;
    private final OperationActivityRecorder activityRecorder;
    private final PermissionService permissionService;

    public DocumentController(DocumentService documentService, IBADataService ibaDataService,
                              ClsIbaDataService clsIbaDataService,
                              IbaDataSupport ibaDataSupport,
                              ClsIbaDataSupport clsIbaDataSupport,
                              ObjectMapper objectMapper,
                              SoftTypeInstanceService softTypeInstanceService,
                              OperationActivityRecorder activityRecorder,
                              PermissionService permissionService) {
        this.documentService = documentService;
        this.ibaDataService = ibaDataService;
        this.clsIbaDataService = clsIbaDataService;
        this.ibaDataSupport = ibaDataSupport;
        this.clsIbaDataSupport = clsIbaDataSupport;
        this.objectMapper = objectMapper;
        this.softTypeInstanceService = softTypeInstanceService;
        this.activityRecorder = activityRecorder;
        this.permissionService = permissionService;
    }

    /**
     * 创建文档。
     *
     * <p>创建编排已收敛到 {@code DocumentInstanceCreator}，本方法通过
     * {@code createForHost("DOCUMENT", …)} 复用同一实现，避免与统一入口逻辑分叉。
     *
     * <p>宿主强校验：{@code /documents} 只创建 DOCUMENT 宿主对象；若类型宿主不是 DOCUMENT
     * 将显式返回 400，而非静默写入 ck_document。
     */
    @PostMapping
    @RequirePermission(action = Action.CREATE, containerTarget = true)
    public ApiResponse<Document> create(@RequestBody Map<String, Object> body) {
        try {
            String typeCode = ibaDataSupport.getString(body, "typeDefinitionCode");
            SoftTypeInstanceResult result = softTypeInstanceService.createForHost(
                    IBA_ENTITY_TYPE, typeCode != null ? typeCode : IBA_ENTITY_TYPE, body);
            Document created = (Document) result.getEntity();
            String effectiveType = created.getTypeDefinitionCode() != null
                    ? created.getTypeDefinitionCode() : (typeCode != null ? typeCode : IBA_ENTITY_TYPE);
            recordDocOp("创建文档", effectiveType, created, null);
            return ApiResponse.ok(created);
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(400, e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "创建文档失败: " + e.getMessage());
        }
    }

    /** 更新文档 */
    @PutMapping("/{oid}")
    @RequirePermission(action = Action.EDIT, objectType = "DOCUMENT")
    public ApiResponse<Document> update(@PathVariable String oid, @RequestBody Map<String, Object> body) {
        try {
            // 更新编排已收敛到 DocumentServiceImpl#updateInstance，与统一入口共用同一实现
            Object entity = softTypeInstanceService.updateForHost(IBA_ENTITY_TYPE, oid, body);
            Document updated = (Document) entity;
            recordDocOp("更新文档", updated.getTypeDefinitionCode(), updated, null);
            return ApiResponse.ok(updated);
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(404, e.getMessage());
        } catch (UnsupportedOperationException e) {
            return ApiResponse.fail(501, e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "更新文档失败: " + e.getMessage());
        }
    }

    /** 重命名文档 */
    @PutMapping("/{oid}/rename")
    @RequirePermission(action = Action.EDIT, objectType = "DOCUMENT")
    public ApiResponse<Document> rename(@PathVariable String oid, @RequestBody Map<String, Object> body) {
        try {
            String name = body.get("name") != null ? body.get("name").toString() : null;
            if (name == null || name.trim().isEmpty()) {
                return ApiResponse.fail(400, "名称不能为空");
            }
            Document renamed = documentService.rename(oid, name.trim());
            recordDocOp("重命名文档", renamed.getTypeDefinitionCode(), renamed, null);
            return ApiResponse.ok(renamed);
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(404, e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "重命名失败: " + e.getMessage());
        }
    }

    /** 移动文档到新的容器/阶段/文件夹位置 */
    @PutMapping("/{oid}/move")
    @RequirePermission(action = Action.EDIT, objectType = "DOCUMENT", checkTargetContainer = true)
    public ApiResponse<Document> move(@PathVariable String oid, @RequestBody Map<String, Object> body) {
        try {
            String containerOid = body.get("containerOid") != null ? body.get("containerOid").toString() : null;
            String containerType = body.get("containerType") != null ? body.get("containerType").toString() : null;
            String folderOid = body.get("folderOid") != null ? body.get("folderOid").toString() : null;
            String stageOid = body.get("stageOid") != null ? body.get("stageOid").toString() : null;
            if (containerOid == null || containerOid.trim().isEmpty() || containerType == null) {
                return ApiResponse.fail(400, "产品系列/型号不能为空");
            }
            Document moved = documentService.move(oid, containerOid, containerType, folderOid, stageOid);
            recordDocOp("移动文档", moved.getTypeDefinitionCode(), moved, null);
            return ApiResponse.ok(moved);
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(404, e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "移动失败: " + e.getMessage());
        }
    }

    /** 删除文档（含全部子版本） */
    @DeleteMapping("/{oid}")
    @RequirePermission(action = Action.DELETE, objectType = "DOCUMENT")
    public ApiResponse<Void> delete(@PathVariable String oid) {
        try {
            Object detail = detailForLog(oid);
            String typeCode = typeCodeOf(detail);
            documentService.delete(oid);
            recordDocOp("删除文档", typeCode, detail, oid);
            return ApiResponse.ok();
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(404, e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "删除文档失败: " + e.getMessage());
        }
    }

    /** 删除文档的最新小版本（仅删除最新 iteration） */
    @DeleteMapping("/{oid}/latest-iteration")
    @RequirePermission(action = Action.DELETE, objectType = "DOCUMENT")
    public ApiResponse<Void> deleteLatestIteration(@PathVariable String oid) {
        try {
            Object detail = detailForLog(oid);
            String typeCode = typeCodeOf(detail);
            documentService.deleteLatestIteration(oid);
            recordDocOp("删除文档最新小版本", typeCode, detail, oid);
            return ApiResponse.ok();
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(404, e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "删除最新小版本失败: " + e.getMessage());
        }
    }

    /** 新建视图版本（创建新的大版本 revision+1，iteration=1） */
    @PostMapping("/{oid}/new-view-version")
    @RequirePermission(action = Action.EDIT, objectType = "DOCUMENT")
    public ApiResponse<Void> newViewVersion(@PathVariable String oid) {
        try {
            Object detail = detailForLog(oid);
            String typeCode = typeCodeOf(detail);
            documentService.newViewVersion(oid);
            recordDocOp("新建文档视图版本", typeCode, detail, oid);
            return ApiResponse.ok();
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(404, e.getMessage());
        } catch (Exception e) {
            return ApiResponse.fail(500, "新建视图版本失败: " + e.getMessage());
        }
    }

    /** 记录一次文档操作日志 */
    private void recordDocOp(String action, String typeCode, Object entity, String fallbackOid) {
        String effectiveType = typeCode != null ? typeCode : IBA_ENTITY_TYPE;
        activityRecorder.record(action,
                activityRecorder.targetNameOf(entity, fallbackOid),
                activityRecorder.resolveTypeName(effectiveType, "文档"),
                "/product");
    }

    private Object detailForLog(String oid) {
        try {
            return softTypeInstanceService.getForHost(IBA_ENTITY_TYPE, oid, null);
        } catch (Exception e) {
            return null;
        }
    }

    private String typeCodeOf(Object detail) {
        if (detail instanceof Map) {
            Object code = ((Map<?, ?>) detail).get("typeDefinitionCode");
            if (code != null) {
                return code.toString();
            }
        }
        return null;
    }

    /**
     * 查询单个文档（附加对象实例的分类 IBA 值，便于编辑回填）。
     *
     * <p>读取编排已收敛到 {@code DocumentInstanceCreator#get}，与统一入口共用同一实现。
     */
    @GetMapping("/{oid}")
    @RequirePermission(action = Action.READ, objectType = "DOCUMENT")
    public ApiResponse<Map<String, Object>> getByOid(@PathVariable String oid) {
        Object entity = softTypeInstanceService.getForHost(IBA_ENTITY_TYPE, oid, null);
        if (entity == null) {
            return ApiResponse.fail(404, "文档不存在: " + oid);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>) entity;
        return ApiResponse.ok(result);
    }

    /** 查询文档列表（支持 containerOid / stageOid / folderOid 过滤） */
    @GetMapping
    public ApiResponse<List<Document>> list(
            @RequestParam(required = false) String containerOid,
            @RequestParam(required = false) String stageOid,
            @RequestParam(required = false) String folderOid) {
        try {
            List<Document> docs;
            if (folderOid != null) {
                docs = documentService.findByFolder(folderOid);
            } else if (containerOid != null && stageOid != null) {
                docs = documentService.findByContainerAndStage(containerOid, stageOid);
            } else if (containerOid != null) {
                docs = documentService.findByContainerOid(containerOid);
            } else {
                return ApiResponse.fail(400, "请提供 containerOid 或 folderOid 参数");
            }
            return ApiResponse.ok(filterVisible(docs, Document::getContainerOid,
                    Document::getTypeDefinitionCode));
        } catch (Exception e) {
            return ApiResponse.fail(500, "查询文档失败: " + e.getMessage());
        }
    }

    /** 查询文件夹下的文档（含迭代、生命周期、类型名等详情），用于阶段页面 DataTable 展示 */
    @GetMapping("/folder-details")
    public ApiResponse<List<DocumentVO>> listFolderDetails(@RequestParam String folderOid) {
        try {
            List<DocumentVO> vos = documentService.findVOsByFolder(folderOid);
            return ApiResponse.ok(filterVisible(vos, DocumentVO::getContainerOid,
                    DocumentVO::getTypeDefinitionCode));
        } catch (Exception e) {
            return ApiResponse.fail(500, "查询文档详情失败: " + e.getMessage());
        }
    }

    /** 查询文档历史版本（所有子版本），附加主对象 clsOid、实体 IBA 属性值（ck_type_iba_data）与迭代级分类 IBA 属性值（ck_cls_iba_data，entity_oid = 迭代 oid） */
    @GetMapping("/{oid}/iterations")
    @RequirePermission(action = Action.READ, objectType = "DOCUMENT")
    public ApiResponse<List<Map<String, Object>>> iterations(@PathVariable String oid) {
        List<DocumentIteration> iterations = documentService.findIterationsByMaster(oid);
        Document master = documentService.findByOid(oid);
        String clsOid = master != null ? master.getClsOid() : null;
        Map<String, Object> entityIba = ibaDataService.getValues(IBA_ENTITY_TYPE, oid);

        List<Map<String, Object>> result = new ArrayList<>();
        for (DocumentIteration iter : iterations) {
            Map<String, Object> map = objectMapper.convertValue(iter, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
            Map<String, Object> clsIba = clsOid != null ? clsIbaDataService.getValues(iter.getOid(), clsOid) : null;
            map.put("clsOid", clsOid);
            map.put("entityIba", entityIba);
            map.put("clsIba", clsIba);
            result.add(map);
        }
        return ApiResponse.ok(result);
    }

    /**
     * 读侧可见性过滤（P2）：按「容器 + 对象类型编码」过滤列表；开关关闭或管理员不限。
     */
    private <T> List<T> filterVisible(List<T> items, Function<T, String> containerGetter,
                                      Function<T, String> typeCodeGetter) {
        if (items == null || items.isEmpty()) {
            return items;
        }
        java.util.function.BiPredicate<String, String> access =
                permissionService.containerObjectAccess(Action.READ);
        List<T> result = new ArrayList<>();
        for (T item : items) {
            String containerOid = containerGetter.apply(item);
            if (containerOid != null && access.test(containerOid, typeCodeGetter.apply(item))) {
                result.add(item);
            }
        }
        return result;
    }

}
