/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.cad.controller;

import cn.ck.plm.base.entity.CKFile;
import cn.ck.plm.base.service.FileStorageService;
import cn.ck.plm.base.service.api.CKFileService;
import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.base.util.UserContext;
import cn.ck.plm.bom.entity.BomLinks;
import cn.ck.plm.bom.service.api.BomLinksService;
import cn.ck.plm.cad.service.CadIntegrationConfigService;
import cn.ck.plm.document.entity.EngDocMemberLink;
import cn.ck.plm.document.entity.EngDocPartLink;
import cn.ck.plm.document.mapper.EngineeringDocumentMapper;
import cn.ck.plm.document.service.EngDocPartLinkService;
import cn.ck.plm.document.service.api.EngDocStructureService;
import cn.ck.plm.cad.service.api.CadConvertService;
import cn.ck.plm.checkout.service.impl.CheckoutOperationServiceImpl;
import cn.ck.plm.iam.dto.ApiResponse;
import cn.ck.plm.iam.entity.User;
import cn.ck.plm.iam.service.api.UserService;
import cn.ck.plm.permission.model.Action;
import cn.ck.plm.permission.service.api.PermissionService;
import cn.ck.plm.permission.service.impl.EngDocumentPermissionGuard;
import cn.ck.plm.part.entity.Part;
import cn.ck.plm.part.entity.PartIteration;
import cn.ck.plm.part.mapper.PartMapper;
import cn.ck.plm.part.service.api.PartService;
import cn.ck.plm.softtype.dto.SoftTypeInstanceResult;
import cn.ck.plm.softtype.service.api.IBADataService;
import cn.ck.plm.softtype.service.api.SoftTypeInstanceService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Creo 插件「检入 3D 数模」接收端点。
 *
 * <p>接收插件打包的 zip（manifest.json + step/*.step + source/*），完成：
 * <ol>
 *   <li>安全解包（防 Zip Slip）；</li>
 *   <li>STEP / 原文件分别落盘并登记 CKFile；</li>
 *   <li>按 manifest 为每个模型创建或更新工程文档（含参数属性 IBA）；</li>
 *   <li>按机械设计集成配置自动同步 Part、BOM 行与 Part 属性；</li>
 *   <li>以 STEP 为源异步提交轻量化转换（不阻塞本请求）。</li>
 * </ol>
 */
@RestController
@RequestMapping("/api/cad-checkin")
public class CadCheckinController {

    private static final Logger log = LoggerFactory.getLogger(CadCheckinController.class);

    private final CKFileService ckFileService;
    private final FileStorageService fileStorage;
    private final UserService userService;
    private final SoftTypeInstanceService softTypeInstanceService;
    private final CadConvertService cadConvertService;
    private final ObjectMapper objectMapper;
    private final EngineeringDocumentMapper engDocumentMapper;
    private final EngDocStructureService engDocStructureService;
    private final CheckoutOperationServiceImpl checkoutOperationService;
    private final CadIntegrationConfigService cadIntegrationConfigService;
    private final BomLinksService bomLinksService;
    private final PartService partService;
    private final PartMapper partMapper;
    private final IBADataService ibaDataService;
    private final EngDocPartLinkService engDocPartLinkService;
    private final PermissionService permissionService;
    private final EngDocumentPermissionGuard engDocGuard;

    public CadCheckinController(CKFileService ckFileService,
                                FileStorageService fileStorage,
                                UserService userService,
                                SoftTypeInstanceService softTypeInstanceService,
                                CadConvertService cadConvertService,
                                ObjectMapper objectMapper,
                                EngineeringDocumentMapper engDocumentMapper,
                                EngDocStructureService engDocStructureService,
                                CheckoutOperationServiceImpl checkoutOperationService,
                                CadIntegrationConfigService cadIntegrationConfigService,
                                BomLinksService bomLinksService,
                                PartService partService,
                                PartMapper partMapper,
                                IBADataService ibaDataService,
                                EngDocPartLinkService engDocPartLinkService,
                                PermissionService permissionService,
                                EngDocumentPermissionGuard engDocGuard) {
        this.ckFileService = ckFileService;
        this.fileStorage = fileStorage;
        this.userService = userService;
        this.softTypeInstanceService = softTypeInstanceService;
        this.cadConvertService = cadConvertService;
        this.objectMapper = objectMapper;
        this.engDocumentMapper = engDocumentMapper;
        this.engDocStructureService = engDocStructureService;
        this.checkoutOperationService = checkoutOperationService;
        this.cadIntegrationConfigService = cadIntegrationConfigService;
        this.bomLinksService = bomLinksService;
        this.partService = partService;
        this.partMapper = partMapper;
        this.ibaDataService = ibaDataService;
        this.engDocPartLinkService = engDocPartLinkService;
        this.permissionService = permissionService;
        this.engDocGuard = engDocGuard;
    }

    /** 三维检入权限：已有工程数据需 EDIT，新建模型需目标容器上的 ENG_DOCUMENT CREATE */
    private String checkCheckinPermission(String containerOid, List<Map<String, Object>> models) {
        if (!permissionService.isContainerPermissionEnabled() || permissionService.isSystemPrincipal()) {
            return null;
        }
        String userOid = permissionService.currentUserOid();
        if (userOid == null) {
            return "无法识别当前用户，无权执行该操作";
        }
        if (permissionService.isAdmin(userOid)) {
            return null;
        }
        boolean hasNew = false;
        for (Map<String, Object> model : models) {
            if (model == null) continue;
            String status = str(model.get("changeStatus"));
            String oid = str(model.get("engDocOid"));
            if ("Unchanged".equals(status)) {
                if (oid != null && !oid.isEmpty() && !engDocGuard.canEngDoc(oid, Action.EDIT)) {
                    return "没有权限对该工程数据执行 EDIT 操作";
                }
                continue;
            }
            if (oid == null || oid.isEmpty()) {
                hasNew = true;
            } else if (!engDocGuard.canEngDoc(oid, Action.EDIT)) {
                return "没有权限对该工程数据执行 EDIT 操作";
            }
        }
        if (hasNew) {
            if (containerOid == null || containerOid.trim().isEmpty()) {
                return "缺少目标容器，仅管理员可执行该操作";
            }
            if (!engDocGuard.canContainer(containerOid, Action.CREATE)) {
                return "没有权限在该容器中创建工程数据";
            }
        }
        return null;
    }

    private String getCurrentTenantOid() {
        String username = UserContext.get();
        if (username != null) {
            User user = userService.findByUsername(username);
            if (user != null && user.getTenantOid() != null) {
                return user.getTenantOid();
            }
        }
        return TenantContext.get();
    }

    /**
     * 按数模文件名反查归属系列/型号。
     * 用于 Creo 插件打开已存在的装配/零件时，自动选中其归属容器。
     */
    @GetMapping("/find-container")
    public ApiResponse<Map<String, Object>> findContainer(
            @RequestParam("fileName") String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) {
            return ApiResponse.fail(400, "fileName 不能为空");
        }
        // 兼容带路径的文件名，取最后一段
        String baseName = fileName.replace('\\', '/');
        int slash = baseName.lastIndexOf('/');
        if (slash >= 0) baseName = baseName.substring(slash + 1);

        java.util.List<Map<String, Object>> rows =
                engDocumentMapper.selectContainerByFileName(baseName, getCurrentTenantOid());
        if (rows == null || rows.isEmpty()) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("found", false);
            return ApiResponse.ok(empty);
        }
        Map<String, Object> first = rows.get(0);
        Map<String, Object> data = new LinkedHashMap<>(first);
        data.put("found", true);
        data.put("candidates", rows);
        return ApiResponse.ok(data);
    }

    /**
     * 批量反查数模在 CK-PLM 库中的归属（检入时一次查所有未命中模型，消除 N+1 请求）。
     * POST /api/cad-checkin/find-existing  body: ["a.prt","b.asm",...]
     * 返回: { "a.prt": {engDocOid, containerType, containerName, resourceCode, displayVersion, ...}, ... }
     * 未命中的文件名不出现在结果中。
     */
    @PostMapping("/find-existing")
    public ApiResponse<Map<String, Object>> findExisting(
            @RequestBody java.util.List<String> fileNames) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (fileNames == null || fileNames.isEmpty()) return ApiResponse.ok(result);
        // 去重、去空、限长（防止超大请求）
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (String n : fileNames) {
            if (n != null && !n.trim().isEmpty() && names.size() < 2000) {
                String base = n.replace('\\', '/');
                int slash = base.lastIndexOf('/');
                names.add(slash >= 0 ? base.substring(slash + 1) : base);
            }
        }
        if (names.isEmpty()) return ApiResponse.ok(result);
        try {
            java.util.List<java.util.Map<String, Object>> rows =
                    engDocumentMapper.selectContainersByFileNames(
                            new ArrayList<>(names), getCurrentTenantOid());
            if (rows != null) {
                // 插件可能按工程数据 name 反查，也可能按文件名反查；同一租户内没有 name 唯一索引，
                // 多条命中时按 cadName > fileName > engDocName 的优先级取一条，避免后到的行随意覆盖。
                for (String requested : names) {
                    java.util.Map<String, Object> hit = pickBestMatch(rows, requested);
                    if (hit == null) continue;
                    result.put(requested, hit);
                    result.put(requested.toLowerCase(Locale.ROOT), hit);
                }
            }
        } catch (Exception ex) {
            log.error("find-existing failed for {} filenames", names.size(), ex);
            return ApiResponse.fail(500, "find-existing failed: " + ex.getMessage());
        }
        return ApiResponse.ok(result);
    }

    /**
     * 存量数据回填：按插件提供的最新 manifest.assemblyTree 重建装配 member_link。
     * 不上传文件，仅复用已检入的工程文档 oid。
     */
    @PostMapping("/rebuild-structure")
    public ApiResponse<Map<String, Object>> rebuildStructure(@RequestBody Map<String, Object> body) {
        Object treeObj = body.get("assemblyTree");
        if (!(treeObj instanceof List)) {
            return ApiResponse.fail(400, "缺少 assemblyTree");
        }
        List<Map<String, Object>> models = (List<Map<String, Object>>) body.get("models");
        if (models == null || models.isEmpty()) {
            return ApiResponse.fail(400, "缺少 models 映射");
        }

        Map<String, String> nameToEngDocOid = new LinkedHashMap<>();
        Map<String, String> nameToIterationOid = new LinkedHashMap<>();
        for (Map<String, Object> model : models) {
            if (model == null) continue;
            String oid = str(model.get("engDocOid"));
            if (oid != null && !oid.isEmpty() && !engDocGuard.canEngDoc(oid, Action.EDIT)) {
                return ApiResponse.fail(403, "没有权限对该工程数据执行 EDIT 操作");
            }
            String name = str(model.get("name"));
            String fileName = str(model.get("fileName"));
            if (name == null || name.isEmpty() || oid == null || oid.isEmpty()) continue;
            nameToEngDocOid.put(name, oid);
            String iter = resolveIterationOid(oid);
            if (iter != null) nameToIterationOid.put(name, iter);
            if (fileName != null && !fileName.isEmpty() && !fileName.equals(name)) {
                nameToEngDocOid.putIfAbsent(fileName, oid);
                if (iter != null) nameToIterationOid.putIfAbsent(fileName, iter);
            }
        }

        Set<String> parentIterations = new LinkedHashSet<>();
        Set<String> linkKeys = new LinkedHashSet<>();
        List<String[]> memberLinks = new ArrayList<>();
        for (Object rootNode : (List<?>) treeObj) {
            collectStructureLinks(rootNode, nameToIterationOid, nameToEngDocOid,
                    parentIterations, linkKeys, memberLinks);
        }
        log.info("存量回填装配成员结构：映射对象={}, 收集链接={}", nameToEngDocOid.size(), memberLinks.size());

        for (String parentIter : parentIterations) {
            engDocStructureService.clearMembers(parentIter);
        }
        int linkCount = 0;
        for (String[] link : memberLinks) {
            engDocStructureService.addMember(link[0], link[1], java.math.BigDecimal.ONE);
            linkCount++;
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("success", true);
        data.put("linkCount", linkCount);
        data.put("mappedModels", nameToEngDocOid.size());
        return ApiResponse.ok(data);
    }

    /**
     * 检入 3D 数模包。
     *
     * <p>整体事务：工程文档创建/更新、迭代落库、装配成员链接构建必须在同一事务内，
     * 否则会出现"数模已检入成功、但 member_link 构建失败"这种半提交状态（2026-11-27 修复）。
     * 任一步失败都整体回滚；事务内只涉及数据库写，文件落盘与异步轻量化不参与回滚。
     */
    @Transactional(rollbackFor = Exception.class)
    @PostMapping("/checkin-zip")
    public ApiResponse<Map<String, Object>> checkinZip(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "containerOid", required = false) String containerOid,
            @RequestParam(value = "containerType", required = false) String containerType) {
        if (file == null || file.isEmpty()) {
            return ApiResponse.fail(400, "检入包不能为空");
        }

        String tenantOid = getCurrentTenantOid();
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("ckplm-checkin-");
            unzipSafely(file.getInputStream(), tempDir);

            // 读 manifest.json
            Path manifestPath = tempDir.resolve("manifest.json");
            if (!Files.exists(manifestPath)) {
                return ApiResponse.fail(400, "检入包缺少 manifest.json");
            }
            Map<String, Object> manifest = objectMapper.readValue(
                    Files.readAllBytes(manifestPath), Map.class);
            String manifestContainerOid = str(manifest.get("containerOid"));
            String manifestContainerType = str(manifest.get("containerType"));
            if (containerOid == null || containerOid.isEmpty()) containerOid = manifestContainerOid;
            if (containerType == null || containerType.isEmpty()) containerType = manifestContainerType;
            // CAD 来源由插件在 manifest 中声明（兼容旧包：缺省 CREO）
            String cadTool = str(manifest.get("cadTool"));
            if (cadTool == null || cadTool.isEmpty()) cadTool = "CREO";
            List<Map<String, Object>> models = (List<Map<String, Object>>) manifest.get("models");
            if (models == null || models.isEmpty()) {
                return ApiResponse.fail(400, "manifest 中没有模型信息");
            }
            String denied = checkCheckinPermission(containerOid, models);
            if (denied != null) {
                return ApiResponse.fail(403, denied);
            }

            // STEP 按模型各自的 stepFile 字段关联（step/0_XXX.step 等）
            Path stepDir = tempDir.resolve("step");

            List<Map<String, Object>> results = new ArrayList<>();
            int successCount = 0;
            int failCount = 0;
            int convertCount = 0;
            String firstIterationOid = null;

            // 用于构建装配结构：模型名 -> 工程文档 oid / 迭代 oid
            Map<String, String> nameToEngDocOid = new LinkedHashMap<>();
            Map<String, String> nameToIterationOid = new LinkedHashMap<>();

            for (Map<String, Object> model : models) {
                String fileName = str(model.get("fileName"));
                String engDocOid = str(model.get("engDocOid"));
                String changeStatus = str(model.get("changeStatus"));
                // 插件端可能把「已存在于其它系列/型号」的数模判成新增（engDocOid 为空）。
                // 工程数据 name 在租户内没有唯一索引，服务端按 模型名/文件名/去扩展名 在整个租户内
                // 再反查一次；命中就复用原工程文档，更新分支不会改 containerOid/containerType，
                // 因此不会把数模挪到当前检入对话框所选的系列/型号下重复建档。
                if ((engDocOid == null || engDocOid.isEmpty()) && !"Unchanged".equals(changeStatus)) {
                    String existing = resolveExistingEngDocOid(str(model.get("name")), fileName, tenantOid);
                    if (existing != null) {
                        engDocOid = existing;
                        log.info("Checkin: 插件未命中但租户内已存在同名工程数据，复用 {} 保持原归属: name={}, file={}",
                                existing, str(model.get("name")), fileName);
                    }
                }
                // 未修改的模型：内容指纹与服务端一致，不上传文件、不创建/更新文档。
                // 该模型在检出时已经生成了 iteration+1 的检出副本（A.3），
                // 这里必须取消检出（丢弃 A.3、恢复 A.2 为 latest），否则版本会白白升级。
                if ("Unchanged".equals(changeStatus)) {
                    String modelName = str(model.get("name"));
                    if (modelName != null && !modelName.isEmpty() && engDocOid != null && !engDocOid.isEmpty()) {
                        nameToEngDocOid.put(modelName, engDocOid);
                        String iter = resolveIterationOid(engDocOid);
                        if (iter != null) nameToIterationOid.put(modelName, iter);
                        // 非级联取消检出：只撤销本实体，避免误删其它已修改子件的检出副本
                        try {
                            String user = UserContext.get();
                            checkoutOperationService.undoCheckoutSingle("ENG_DOCUMENT", engDocOid, user);
                            log.info("Checkin: undo-checkout for unchanged model {} ({})", modelName, engDocOid);
                        } catch (IllegalStateException notCheckedOut) {
                            // 未被检出（例如原本就没检出）属正常，忽略
                            log.debug("Checkin: {} not checked out, skip undo", modelName);
                        } catch (Exception ex) {
                            // 单个取消检出失败不阻断整个检入，但记录警告
                            log.warn("Checkin: undo-checkout failed for {} ({}): {}",
                                     modelName, engDocOid, ex.getMessage());
                        }
                        // 取消检出会丢弃 A.3 检出副本、恢复 A.2 为 latest；
                        // 上面提前解析的 iter 已失效，必须重新取，否则自动 BOM 建关联时
                        // 传入已删除的迭代 oid，报「工程数据没有可用迭代」。
                        String restored = resolveIterationOid(engDocOid);
                        if (restored != null && !restored.isEmpty()) {
                            nameToIterationOid.put(modelName, restored);
                        } else {
                            nameToIterationOid.remove(modelName);
                        }
                    }
                    continue;
                }
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("fileName", fileName);
                try {
                    // 原文件（CAD 源文件 prt/asm）落盘
                    String sourceCkfileOid = null;
                    Path src = tempDir.resolve("source").resolve(fileName);
                    if (Files.exists(src)) {
                        sourceCkfileOid = storeAsCkFile(src, tenantOid,
                                FileStorageService.FileCategory.CAD);
                    }

                    // 该模型对应的 STEP 交换文件落盘（轻量化的实际源）
                    String stepFileRef = str(model.get("stepFile"));
                    String modelStepCkfileOid = null;
                    if (stepFileRef != null && !stepFileRef.isEmpty()) {
                        Path modelStep = tempDir.resolve(stepFileRef).normalize();
                        if (modelStep.toAbsolutePath().startsWith(tempDir.toAbsolutePath())
                                && Files.exists(modelStep)) {
                            try {
                                modelStepCkfileOid = storeAsCkFile(modelStep, tenantOid,
                                        FileStorageService.FileCategory.CAD);
                            } catch (Exception ex) {
                                log.warn("登记数模 STEP 失败: {} - {}", fileName, ex.getMessage());
                            }
                        }
                    }
                    if (modelStepCkfileOid == null) {
                        Path fallback = findFirst(stepDir, ".step", ".stp");
                        if (fallback != null) {
                            try {
                                modelStepCkfileOid = storeAsCkFile(fallback, tenantOid,
                                        FileStorageService.FileCategory.CAD);
                            } catch (Exception ex) {
                                log.warn("登记兜底 STEP 失败: {} - {}", fileName, ex.getMessage());
                            }
                        }
                    }

                    // 参数属性：转成 IBA（clsIbaValues 前缀约定由 exists 的 IBA 机制决定，这里按原名传入）
                    Object params = model.get("parameters");

                    String engDocOidResult;
                    String iterationOid;
                    String displayVersion = null;
                    if (engDocOid == null || engDocOid.isEmpty()) {
                        // 新增工程文档
                        Map<String, Object> body = new LinkedHashMap<>();
                        body.put("typeDefinitionCode", "THREE_D");
                        body.put("name", str(model.get("name")));
                        body.put("containerOid", containerOid);
                        body.put("containerType", containerType != null ? containerType : "PRODUCT_LINE");
                        body.put("ckfileOid", sourceCkfileOid);
                        body.put("stepCkfileOid", modelStepCkfileOid);
                        body.put("cadName", fileName);
                        body.put("cadType", str(model.get("type")));
                        body.put("cadTool", cadTool);
                        if (params != null) body.put("parameters", params);

                        SoftTypeInstanceResult created =
                                softTypeInstanceService.create("THREE_D", body);
                        engDocOidResult = created.getOid();
                        iterationOid = created.getIterationOid();
                        // 兜底：部分软类型能力未回填 iterationOid 时，按工程文档 oid 回查最新迭代
                        if (iterationOid == null || iterationOid.isEmpty()) {
                            iterationOid = resolveIterationOid(engDocOidResult);
                            log.warn("新建工程文档未返回 iterationOid，已回查: name={} engDocOid={} iter={}",
                                    str(model.get("name")), engDocOidResult, iterationOid);
                        }
                        displayVersion = created.getDisplayVersion();
                    } else {
                        // 更新已有工程文档最新版本
                        Map<String, Object> body = new LinkedHashMap<>();
                        if (sourceCkfileOid != null) body.put("ckfileOid", sourceCkfileOid);
                        body.put("stepCkfileOid", modelStepCkfileOid);
                        body.put("cadName", fileName);
                        body.put("cadType", str(model.get("type")));
                        body.put("cadTool", cadTool);
                        // 与 create 分支一致用 THREE_D。主数据身份字段（containerOid/containerType/name/
                        // typeDefinitionCode）由 updateInstance() 的 PATCH 语义从 existing 自动回填，
                        // 这里不能覆盖——否则会把文档改到检入对话框所选容器（可能是 PRODUCT_LINE），
                        // 与其原本所属的 PRODUCT_MODEL 不一致，导致从产品型号数模列表消失。
                        body.put("typeDefinitionCode", "THREE_D");
                        softTypeInstanceService.update("THREE_D", engDocOid, body);
                        engDocOidResult = engDocOid;
                        iterationOid = resolveIterationOid(engDocOid);
                        displayVersion = resolveIterationVersion(engDocOid);
                        // 检入包已上传、文档属性已更新：服务端统一清除检出锁
                        // （把检出副本 checkedOut 置 false），不再依赖插件端额外调用。
                        try {
                            checkoutOperationService.checkin("ENG_DOCUMENT", engDocOid, UserContext.get());
                            log.info("Checkin: cleared checkout lock for modified model {} ({})",
                                     str(model.get("name")), engDocOid);
                        } catch (IllegalStateException notCheckedOut) {
                            log.debug("Checkin: {} not checked out, skip checkin unlock", str(model.get("name")));
                        } catch (Exception ex) {
                            log.warn("Checkin: checkin unlock failed for {} ({}): {}",
                                     str(model.get("name")), engDocOid, ex.getMessage());
                        }
                    }
                    if (displayVersion == null || displayVersion.isEmpty()) {
                        displayVersion = resolveIterationVersion(engDocOidResult);
                    }

                    // 异步提交轻量化（用该模型自己的 STEP 作为源）
                    if (iterationOid != null && modelStepCkfileOid != null) {
                        try {
                            cadConvertService.submit(iterationOid, modelStepCkfileOid);
                            convertCount++;
                        } catch (Exception ex) {
                            log.warn("提交轻量化失败: {} - {}", fileName, ex.getMessage());
                        }
                    }

                    // 记录映射，供后续构建装配成员结构
                    String modelName = str(model.get("name"));
                    if (modelName != null && !modelName.isEmpty()) {
                        nameToEngDocOid.put(modelName, engDocOidResult);
                        if (iterationOid != null) nameToIterationOid.put(modelName, iterationOid);
                    }

                    if (firstIterationOid == null) firstIterationOid = iterationOid;
                    one.put("success", true);
                    one.put("engDocOid", engDocOidResult);
                    one.put("sourceCkfileOid", sourceCkfileOid);
                    one.put("stepCkfileOid", modelStepCkfileOid);
                    one.put("iterationVersion", displayVersion);
                    one.put("displayVersion", displayVersion);
                    successCount++;
                } catch (Exception e) {
                    log.error("检入模型失败: {}", fileName, e);
                    one.put("success", false);
                    one.put("message", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                    failCount++;
                }
                results.add(one);
            }

            // 补全装配结构映射：
            // 1) 迭代 oid 缺失时按工程文档 oid 回查最新迭代；
            // 2) 同时以「模型名」和「文件名」作为键，兼容 assemblyTree 节点使用任一命名。
            for (Map<String, Object> model : models) {
                String modelName = str(model.get("name"));
                String modelFileName = str(model.get("fileName"));
                String masterOid = modelName != null ? nameToEngDocOid.get(modelName) : null;
                if (masterOid == null || masterOid.isEmpty()) continue;
                String iterOid = nameToIterationOid.get(modelName);
                if (iterOid == null || iterOid.isEmpty()) {
                    iterOid = resolveIterationOid(masterOid);
                    if (iterOid != null && !iterOid.isEmpty()) {
                        nameToIterationOid.put(modelName, iterOid);
                        log.info("补全装配结构迭代映射: name={} iter={}", modelName, iterOid);
                    }
                }
                if (modelFileName != null && !modelFileName.isEmpty()
                        && !modelFileName.equals(modelName)) {
                    nameToEngDocOid.putIfAbsent(modelFileName, masterOid);
                    if (iterOid != null && !iterOid.isEmpty()) {
                        nameToIterationOid.putIfAbsent(modelFileName, iterOid);
                    }
                }
            }

            // 构建装配成员结构树（EPMMemberLink）
            int structureLinkCount = 0;
            String structureSource = "none";
            String structureError = null;
            boolean hasAssemblyTree = false;
            List<String[]> memberLinks = new ArrayList<>();
            AutoBomResult autoBomResult = AutoBomResult.disabled();
            try {
                Set<String> parentIterations = new LinkedHashSet<>();
                Set<String> linkKeys = new LinkedHashSet<>();

                // 1) 只有真实装配（type=ASSEMBLY 或存在子节点）才构建 member_link；
                //    单零件的退化树（根节点 type=PART、children=[]）没有成员关系，直接跳过。
                Object treeObj = manifest.get("assemblyTree");
                hasAssemblyTree = hasRealAssemblyStructure(treeObj);
                if (hasAssemblyTree) {
                    structureSource = "assemblyTree";
                    for (Object rootNode : (List<?>) treeObj) {
                        collectStructureLinks(rootNode, nameToIterationOid, nameToEngDocOid,
                                parentIterations, linkKeys, memberLinks);
                    }
                    // 树没收集到链接时回退到 models[].parentName 平铺关系
                    if (memberLinks.isEmpty()) {
                        log.warn("assemblyTree 未收集到成员链接，回退到 models.parentName 平铺关系");
                        structureSource = "models.parentName(fallback)";
                        for (Map<String, Object> model : models) {
                            String parentName = str(model.get("parentName"));
                            String childName = str(model.get("name"));
                            registerStructureLink(nameToIterationOid.get(parentName),
                                    nameToEngDocOid.get(childName),
                                    nameToIterationOid.get(childName), childName,
                                    parentIterations, linkKeys, memberLinks);
                        }
                    }
                } else if (treeObj instanceof List && !((List<?>) treeObj).isEmpty()) {
                    // 单零件退化树：明确跳过，不构建也不校验，避免误报检入失败
                    structureSource = "single-part(no-assembly)";
                    log.info("assemblyTree 仅含单个零件且无子节点，跳过装配成员链接构建");
                } else {
                    structureSource = "models.parentName(legacy)";
                    for (Map<String, Object> model : models) {
                        String parentName = str(model.get("parentName"));
                        String childName = str(model.get("name"));
                        String parentIter = nameToIterationOid.get(parentName);
                        String childMaster = nameToEngDocOid.get(childName);
                        registerStructureLink(parentIter, childMaster,
                                nameToIterationOid.get(childName), childName,
                                parentIterations, linkKeys, memberLinks);
                    }
                }
                log.info("装配成员结构来源={}, 收集到链接数={}, 映射对象数={}",
                        structureSource, memberLinks.size(), nameToEngDocOid.size());

                // 2) 先清空本轮涉及的父装配迭代旧成员，再幂等重建
                for (String parentIter : parentIterations) {
                    engDocStructureService.clearMembers(parentIter);
                }
                for (String[] link : memberLinks) {
                    EngDocMemberLink member = new EngDocMemberLink();
                    member.setUsedByIterationOid(link[0]);
                    member.setUsesMasterOid(link[1]);
                    member.setQuantity(java.math.BigDecimal.ONE);
                    // CAD 子件名称随链接落库：即使后续工程数据查不到，装配树也能显示 CAD 名称
                    if (link.length > 3) {
                        member.setName(link[3]);
                        member.setAsStoredChildName(link[3]);
                    }
                    engDocStructureService.addMember(member);
                    structureLinkCount++;
                }
                // 真实装配却一条成员链接都没建出来 → 视为失败，整体回滚（单零件已跳过，不会到这里）
                if (hasAssemblyTree && structureLinkCount == 0) {
                    structureError = "未构建任何装配成员链接：请检查 assemblyTree 节点名称是否与 models[].name 一致，"
                            + "以及工程文档迭代 oid 是否有效";
                    log.warn("装配成员结构未构建任何链接: source={} mapped={}",
                            structureSource, nameToEngDocOid.size());
                }
            } catch (Exception e) {
                structureError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                log.error("构建装配成员结构失败", e);
            }

            // 机械设计集成配置开启 autoBuildBom 时，在第 7 步（服务端存储/装配结构）
            // 与第 8 步（返回结果）之间同步创建/更新 Part 与 BOM 行。
            if (structureError == null && failCount == 0) {
                try {
                    autoBomResult = buildAutoBom(models, nameToEngDocOid, nameToIterationOid,
                            memberLinks, containerOid, containerType);
                } catch (Exception e) {
                    autoBomResult = AutoBomResult.failed(
                            e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                    log.error("自动构建 BOM/Part 失败", e);
                }
            }

            // 自动 BOM 属于检入事务的一部分：失败必须整体回滚，避免"数模检入成功、BOM 半写入"
            if (autoBomResult.error != null) {
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                String msg = "检入失败：自动创建/更新 BOM 与 Part 失败，本次检入已整体回滚。"
                        + "原因：" + autoBomResult.error;
                log.error(msg);
                return ApiResponse.fail(500, msg);
            }

            // 装配成员链接写入失败 → 回滚整个检入事务，不能让"数模检入成功、结构构建失败"半提交
            if (structureError != null) {
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                String msg = "检入失败：数模已处理，但装配成员结构构建失败，本次检入已整体回滚。"
                        + "原因：" + structureError;
                log.error(msg);
                return ApiResponse.fail(500, msg);
            }
            // 任一个数模检入失败 → 整体回滚，保持"要么全成功要么全失败"
            if (failCount > 0) {
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                String msg = "检入失败：有 " + failCount + " 个数模处理失败，本次检入已整体回滚。";
                log.error(msg);
                return ApiResponse.fail(500, msg);
            }

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("successCount", successCount);
            data.put("failCount", failCount);
            data.put("convertCount", convertCount);
            data.put("structureLinkCount", structureLinkCount);
            data.put("structureSource", structureSource);
            data.put("structureError", structureError);
            data.put("autoBomEnabled", autoBomResult.enabled);
            data.put("partSyncCount", autoBomResult.partCount);
            data.put("bomLinkCount", autoBomResult.bomLinkCount);
            data.put("autoBomError", autoBomResult.error);
            data.put("mappedModelCount", nameToEngDocOid.size());
            data.put("iterationOid", firstIterationOid);
            data.put("results", results);
            return ApiResponse.ok(data);
        } catch (Exception e) {
            // 异常已被本方法吞掉并转成 fail 响应，@Transactional 不会因它自动回滚，需显式标记
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            log.error("处理检入包失败", e);
            return ApiResponse.fail(500, "处理检入包失败: " + e.getMessage());
        } finally {
            if (tempDir != null) {
                deleteRecursively(tempDir);
            }
        }
    }

    // ==================== 自动 BOM / Part（机械设计集成配置） ====================

    private static class AutoBomResult {
        private boolean enabled;
        private int partCount;
        private int bomLinkCount;
        private String error;

        static AutoBomResult disabled() {
            return new AutoBomResult();
        }

        static AutoBomResult failed(String error) {
            AutoBomResult result = new AutoBomResult();
            result.enabled = true;
            result.error = error;
            return result;
        }
    }

    private static class AutoBomPartRef {
        private final String oid;
        private final String iterationOid;

        AutoBomPartRef(String oid, String iterationOid) {
            this.oid = oid;
            this.iterationOid = iterationOid;
        }
    }

    /**
     * 按机械设计集成配置同步 Part 与 BOM。
     *
     * <p>输入是本轮检入已经写好的「工程文档主对象/迭代」与装配成员链接：
     * 每个数模对应一个 Part（通过 EPM Build Rule 记住数模→Part 关系，重复检入走更新），
     * 每条装配成员链接对应一条 BOM 行（父件 Part 迭代 → 子件 Part）。
     */
    private AutoBomResult buildAutoBom(List<Map<String, Object>> models,
                                       Map<String, String> nameToEngDocOid,
                                       Map<String, String> nameToIterationOid,
                                       List<String[]> memberLinks,
                                       String containerOid,
                                       String containerType) {
        AutoBomResult result = new AutoBomResult();
        cn.ck.plm.cad.entity.CadIntegrationConfig config = cadIntegrationConfigService.get();
        result.enabled = Boolean.TRUE.equals(config.getAutoBuildBom());
        if (!result.enabled) {
            return result;
        }

        List<Map<String, Object>> mappings = parseAttributeMappings(config.getAttributeMappings());
        String tenantOid = getCurrentTenantOid();
        String user = UserContext.get();
        Map<String, AutoBomPartRef> partsByEngDoc = new LinkedHashMap<>();
        Map<String, String> engDocByIteration = new LinkedHashMap<>();

        for (Map.Entry<String, String> entry : nameToEngDocOid.entrySet()) {
            String engDocOid = entry.getValue();
            String iterationOid = nameToIterationOid.get(entry.getKey());
            if (engDocOid != null && !engDocOid.isEmpty()
                    && iterationOid != null && !iterationOid.isEmpty()
                    && !iterationOid.equals(engDocOid)) {
                engDocByIteration.putIfAbsent(iterationOid, engDocOid);
            }
        }

        for (Map<String, Object> model : models) {
            String engDocOid = resolveEngDocOidForModel(model, nameToEngDocOid);
            if (engDocOid == null || engDocOid.isEmpty() || partsByEngDoc.containsKey(engDocOid)) {
                continue;
            }
            // 引用件（标准件/库件）属于全局库，不为它新建/更新 Part、也不建 iteration 关联，
            // 但仍要用它已有的 Part 参与 BOM。只解析构建规则指向的 Part，不再查迭代。
            if (Boolean.TRUE.equals(model.get("isReference"))) {
                String refPartOid = findPartOidForReference(engDocOid,
                        str(model.get("fileName")), tenantOid);
                if (refPartOid != null && !refPartOid.isEmpty()) {
                    partsByEngDoc.put(engDocOid, new AutoBomPartRef(refPartOid,
                            resolvePartIterationOid(refPartOid, null)));
                    log.info("自动 BOM：引用件复用已有 Part {} ({})", str(model.get("name")), refPartOid);
                } else {
                    log.warn("自动 BOM：引用件未找到关联 Part，跳过 BOM 行: {}", str(model.get("name")));
                }
                continue;
            }
            String engDocIterationOid = resolveEngDocIterationForModel(model, nameToIterationOid);

            Map<String, Object> ibaValues = new LinkedHashMap<>();
            Map<String, Object> partBody = buildPartBody(model, mappings, ibaValues,
                    containerOid, containerType);
            String partOid = findPartOidByEngDoc(engDocOid);
            AutoBomPartRef partRef;
            if (partOid == null) {
                // 检入生成的是产品结构下的「结构件」子类型（STRUCTURAL）；
                // 第一个参数是能力宿主根类型 PART，第二个才是落库的软类型码，别把父类型当软类型传。
                SoftTypeInstanceResult created =
                        softTypeInstanceService.createForHost("PART", "STRUCTURAL", partBody);
                if (created == null || created.getOid() == null || created.getOid().isEmpty()) {
                    throw new IllegalStateException("创建 Part 未返回 oid: " + engDocOid);
                }
                if (!ibaValues.isEmpty()) {
                    ibaDataService.saveValues("PART", created.getOid(), ibaValues);
                }
                partRef = new AutoBomPartRef(created.getOid(),
                        resolvePartIterationOid(created.getOid(), created.getIterationOid()));
                log.info("自动 BOM：新建 Part {} ({})", created.getNumber(), created.getOid());
            } else {
                Part existingPart = partService.findByOid(partOid);
                if (existingPart == null) {
                    throw new IllegalStateException("构建规则指向的 Part 不存在: " + partOid);
                }
                // PartServiceImpl.update 是 PATCH 语义，主数据身份字段必须回填，否则会被清空
                if (existingPart.getTypeDefinitionCode() != null) {
                    partBody.put("typeDefinitionCode", existingPart.getTypeDefinitionCode());
                }
                if (existingPart.getContainerOid() != null) {
                    partBody.put("containerOid", existingPart.getContainerOid());
                }
                if (existingPart.getContainerType() != null) {
                    partBody.put("containerType", existingPart.getContainerType());
                }
                if (existingPart.getClsOid() != null) {
                    partBody.put("clsOid", existingPart.getClsOid());
                }
                softTypeInstanceService.updateForHost("PART", partOid, partBody);
                updatePartMasterFields(existingPart, partBody, user);
                if (!ibaValues.isEmpty()) {
                    ibaDataService.mergeValues("PART", partOid, ibaValues);
                }
                partRef = new AutoBomPartRef(partOid, resolvePartIterationOid(partOid, null));
                log.info("自动 BOM：更新 Part {}", partOid);
            }
            partsByEngDoc.put(engDocOid, partRef);
            ensureEngDocPartLink(engDocOid, engDocIterationOid, partRef);
            result.partCount++;

            if (engDocIterationOid != null && !engDocIterationOid.isEmpty()
                    && !engDocIterationOid.equals(engDocOid)) {
                engDocByIteration.putIfAbsent(engDocIterationOid, engDocOid);
            }
        }

        Set<String> parentPartIterations = new LinkedHashSet<>();
        List<BomLinks> pendingLinks = new ArrayList<>();
        for (String[] link : memberLinks) {
            String parentEngDocOid = engDocByIteration.get(link[0]);
            if (parentEngDocOid == null) {
                throw new IllegalStateException("无法按装配父迭代反查工程文档: " + link[0]);
            }
            AutoBomPartRef parentPart = partsByEngDoc.get(parentEngDocOid);
            AutoBomPartRef childPart = partsByEngDoc.get(link[1]);
            if (parentPart == null || childPart == null) {
                // 引用件可能没有关联 Part；跳过这条 BOM 行，不能让整批检入回滚
                log.warn("自动 BOM：装配成员未映射到 Part，跳过该 BOM 行: parent={}, child={}",
                        parentEngDocOid, link[1]);
                continue;
            }
            parentPartIterations.add(parentPart.iterationOid);

            BomLinks bomLink = new BomLinks();
            bomLink.setOid(UUID.randomUUID().toString());
            bomLink.setParentIterationOid(parentPart.iterationOid);
            bomLink.setChildPartOid(childPart.oid);
            bomLink.setChildIterationOid(childPart.iterationOid);
            bomLink.setQuantity(1.0);
            bomLink.setUnit("ea");
            bomLink.setTenantOid(tenantOid);
            bomLink.setCreator(user);
            bomLink.setUpdater(user);
            pendingLinks.add(bomLink);
        }

        // 同一父件迭代上的旧行先清掉，重复检入保持幂等；历史版本 Part 迭代不受影响
        for (String parentPartIteration : parentPartIterations) {
            for (BomLinks old : bomLinksService.listByParentIterationOid(parentPartIteration)) {
                bomLinksService.deleteByOid(old.getOid());
            }
        }
        for (BomLinks bomLink : pendingLinks) {
            bomLinksService.create(bomLink);
            result.bomLinkCount++;
        }
        log.info("自动 BOM 完成：Part={}, BOM 行={}, 装配成员={}",
                result.partCount, result.bomLinkCount, memberLinks.size());
        return result;
    }

    private List<Map<String, Object>> parseAttributeMappings(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyList();
        }
        try {
            List<Map<String, Object>> mappings =
                    objectMapper.readValue(json, new TypeReference<List<Map<String, Object>>>() {});
            return mappings != null ? mappings : Collections.emptyList();
        } catch (IOException e) {
            throw new IllegalStateException("Part 属性映射配置不是合法的 JSON 数组: " + json, e);
        }
    }

    /** CAD 参数在 manifest 中是 [{name,value}]，同时兼容直接对象形式。 */
    private Map<String, Object> extractCadParameters(Object raw) {
        Map<String, Object> values = new LinkedHashMap<>();
        if (raw instanceof List) {
            for (Object item : (List<?>) raw) {
                if (!(item instanceof Map)) continue;
                Map<?, ?> param = (Map<?, ?>) item;
                String name = str(param.get("name"));
                if (name == null || name.trim().isEmpty()) continue;
                Object value = param.get("value");
                values.putIfAbsent(name.trim().toLowerCase(Locale.ROOT), value);
                values.putIfAbsent(name.trim(), value);
            }
        } else if (raw instanceof Map) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) raw).entrySet()) {
                String key = str(entry.getKey());
                if (key == null || key.trim().isEmpty()) continue;
                values.putIfAbsent(key.trim().toLowerCase(Locale.ROOT), entry.getValue());
                values.putIfAbsent(key.trim(), entry.getValue());
            }
        }
        return values;
    }

    private Object lookupCadParameter(Map<String, Object> params, String cadAttribute) {
        if (cadAttribute == null || cadAttribute.trim().isEmpty()) return null;
        String key = cadAttribute.trim();
        Object value = params.get(key);
        if (value == null) value = params.get(key.toLowerCase(Locale.ROOT));
        return value == null || "".equals(value) ? null : value;
    }

    private boolean isMappingEnabled(Map<String, Object> mapping) {
        Object enabled = mapping.get("enabled");
        if (enabled == null) return true;
        if (enabled instanceof Boolean) return (Boolean) enabled;
        String text = str(enabled);
        if (text == null || text.trim().isEmpty()) return true;
        String normalized = text.trim().toLowerCase(Locale.ROOT);
        return "true".equals(normalized) || "1".equals(normalized) || "yes".equals(normalized);
    }

    /** 按配置把 CAD 参数写入 Part 创建/更新请求体；非实体字段同时作为实体 IBA 回写。 */
    private Map<String, Object> buildPartBody(Map<String, Object> model,
                                              List<Map<String, Object>> mappings,
                                              Map<String, Object> ibaValues,
                                              String containerOid,
                                              String containerType) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("typeDefinitionCode", "STRUCTURAL");
        if (containerOid != null && !containerOid.isEmpty()) {
            body.put("containerOid", containerOid);
        }
        body.put("containerType", containerType != null ? containerType : "PRODUCT_LINE");
        String fallbackName = str(model.get("name"));
        if (fallbackName == null || fallbackName.isEmpty()) fallbackName = str(model.get("fileName"));
        if (fallbackName != null && !fallbackName.isEmpty()) body.put("name", fallbackName);

        Set<String> coreFields = new HashSet<>(Arrays.asList(
                "oid", "name", "number", "description", "containerOid", "containerType",
                "typeDefinitionCode", "typeDefinitionName", "clsOid", "classificationOid",
                "folderOid", "stageOid", "unit", "source", "view", "ckfileOid", "attachmentOid"));
        Map<String, Object> params = extractCadParameters(model.get("parameters"));
        for (Map<String, Object> mapping : mappings) {
            if (!isMappingEnabled(mapping)) continue;
            String cadAttribute = str(mapping.get("cadAttribute"));
            String partAttribute = str(mapping.get("partAttribute"));
            if (cadAttribute == null || cadAttribute.trim().isEmpty()
                    || partAttribute == null || partAttribute.trim().isEmpty()) continue;
            Object value = lookupCadParameter(params, cadAttribute);
            if (value == null) continue;
            partAttribute = partAttribute.trim();
            body.put(partAttribute, value);
            if (!coreFields.contains(partAttribute)) {
                ibaValues.put(partAttribute, value);
            }
        }
        return body;
    }

    /** PartServiceImpl.update 只更新少数字段，number/name/description 由这里按 CAD 属性显式回写。 */
    private void updatePartMasterFields(Part existingPart, Map<String, Object> body, String user) {
        boolean changed = false;
        if (body.containsKey("number")) {
            existingPart.setNumber(str(body.get("number")));
            changed = true;
        }
        if (body.containsKey("name")) {
            existingPart.setName(str(body.get("name")));
            changed = true;
        }
        if (body.containsKey("description")) {
            existingPart.setDescription(str(body.get("description")));
            changed = true;
        }
        if (changed) {
            existingPart.setUpdater(user);
            existingPart.setUpdatedAt(LocalDateTime.now());
            partMapper.update(existingPart);
        }
    }

    private String findPartOidByEngDoc(String engDocOid) {
        List<EngDocPartLink> links = engDocPartLinkService.findByEngDocument(engDocOid);
        if (links == null || links.isEmpty()) return null;
        // 工程数据可能挂了多条构建规则；优先 OWNER/THREE_D，且逐条尝试直到解析出有效 Part。
        // 历史数据里存在 part_iteration_oid 指向已删除迭代的悬空规则，不能因为一条坏规则
        // 就判定整份工程数据没有 Part（库件引用挂不上 BOM 的根因）。
        List<EngDocPartLink> ordered = new ArrayList<>(links);
        ordered.sort((a, b) -> {
            boolean pa = EngDocPartLink.ASSOC_OWNER.equals(a.getAssocType())
                    && EngDocPartLink.LINK_THREE_D.equals(a.getLinkType());
            boolean pb = EngDocPartLink.ASSOC_OWNER.equals(b.getAssocType())
                    && EngDocPartLink.LINK_THREE_D.equals(b.getLinkType());
            return pb == pa ? 0 : (pb ? 1 : -1);
        });
        for (EngDocPartLink link : ordered) {
            String partOid = resolvePartOidFromLink(link);
            if (partOid != null && !partOid.isEmpty()) return partOid;
        }
        return null;
    }

    private String resolvePartOidFromLink(EngDocPartLink link) {
        if (link == null || link.getPartIterationOid() == null) return null;
        PartIteration iteration = partService.findIterationByOid(link.getPartIterationOid());
        if (iteration != null && iteration.getMasterOid() != null) {
            return iteration.getMasterOid();
        }
        // 兼容历史数据：少数早期记录直接把 partIterationOid 写成了主对象 oid
        if (partService.findByOid(link.getPartIterationOid()) != null) {
            return link.getPartIterationOid();
        }
        return null;
    }

    /**
     * 引用件解析 Part：先用自身构建规则；规则悬空时按同名 CAD 数模回退。
     *
     * <p>标准件库里同一份 CAD 可能存在多份工程数据（历史导入 + 重新导入），旧那份的
     * 构建规则可能已悬空。全局反查命中旧文档时，BOM 会因找不到 Part 而漏掉这条子件。
     */
    private String findPartOidForReference(String engDocOid, String fileName, String tenantOid) {
        String partOid = findPartOidByEngDoc(engDocOid);
        if (partOid != null && !partOid.isEmpty()) return partOid;
        if (fileName == null || fileName.trim().isEmpty()) return null;
        java.util.List<Map<String, Object>> candidates =
                engDocumentMapper.selectContainerByFileName(fileName.trim(), tenantOid);
        if (candidates == null) return null;
        for (Map<String, Object> candidate : candidates) {
            String candidateOid = str(candidate.get("engDocOid"));
            if (candidateOid == null || candidateOid.isEmpty() || candidateOid.equals(engDocOid)) {
                continue;
            }
            String fallback = findPartOidByEngDoc(candidateOid);
            if (fallback != null && !fallback.isEmpty()) {
                log.info("引用件 {} 构建规则悬空，按同名数模 {} 回退到 Part {}",
                        engDocOid, candidateOid, fallback);
                return fallback;
            }
        }
        return null;
    }

    private String resolvePartIterationOid(String partOid, String preferred) {
        if (preferred != null && !preferred.isEmpty()) return preferred;
        PartIteration iteration = partService.findLatestIteration(partOid);
        return iteration != null ? iteration.getOid() : partOid;
    }

    private void ensureEngDocPartLink(String engDocOid, String engDocIterationOid,
                                      AutoBomPartRef part) {
        EngDocPartLink link = new EngDocPartLink();
        link.setEngDocumentOid(engDocOid);
        if (engDocIterationOid != null && !engDocIterationOid.isEmpty()
                && !engDocIterationOid.equals(engDocOid)) {
            link.setEngDocIterationOid(engDocIterationOid);
        }
        link.setPartIterationOid(part.iterationOid);
        link.setAssocType(EngDocPartLink.ASSOC_OWNER);
        link.setLinkType(EngDocPartLink.LINK_THREE_D);
        link.setBuildStructure(true);
        link.setBuildAttribute(true);
        link.setBuildRepresentation(true);
        link.setAssocSource("DERIVED");
        link.setPrimary(true);
        link.setSortOrder(0);
        engDocPartLinkService.create(link);
    }

    private String resolveEngDocOidForModel(Map<String, Object> model,
                                            Map<String, String> nameToEngDocOid) {
        String oid = nameToEngDocOid.get(str(model.get("name")));
        if (oid == null || oid.isEmpty()) oid = nameToEngDocOid.get(str(model.get("fileName")));
        return oid;
    }

    private String resolveEngDocIterationForModel(Map<String, Object> model,
                                                  Map<String, String> nameToIterationOid) {
        String oid = nameToIterationOid.get(str(model.get("name")));
        if (oid == null || oid.isEmpty()) oid = nameToIterationOid.get(str(model.get("fileName")));
        return oid;
    }

    /**
     * assemblyTree 是否真的包含装配结构（需要构建 member_link）。
     *
     * <p>插件对单个零件也会生成一棵"退化树"：根节点 type=PART、children=[]。
     * 这种树没有父子引用关系，不应构建成员链接，更不能因"零链接"判定检入失败（2026-11-27 修复）。
     * 判定标准：任一节点 type=ASSEMBLY 或 children 非空，才算真实装配。
     */
    private boolean hasRealAssemblyStructure(Object treeObj) {
        if (!(treeObj instanceof List)) return false;
        for (Object nodeObj : (List<?>) treeObj) {
            if (nodeObj instanceof Map && hasAssemblyNode((Map<?, ?>) nodeObj)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasAssemblyNode(Map<?, ?> node) {
        String type = str(node.get("type"));
        if (type != null && "ASSEMBLY".equalsIgnoreCase(type.trim())) {
            return true;
        }
        Object children = node.get("children");
        if (children instanceof List && !((List<?>) children).isEmpty()) {
            return true;
        }
        if (children instanceof List) {
            for (Object child : (List<?>) children) {
                if (child instanceof Map && hasAssemblyNode((Map<?, ?>) child)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 递归遍历 manifest 的 assemblyTree，收集 父装配迭代 -> 子件主对象 链接 */
    private void collectStructureLinks(Object nodeObj,
                                       Map<String, String> nameToIterationOid,
                                       Map<String, String> nameToEngDocOid,
                                       Set<String> parentIterations,
                                       Set<String> linkKeys,
                                       List<String[]> memberLinks) {
        if (!(nodeObj instanceof Map)) return;
        Map<?, ?> node = (Map<?, ?>) nodeObj;
        String parentName = str(node.get("name"));
        String parentIter = nameToIterationOid.get(parentName);
        Object childrenObj = node.get("children");
        if (!(childrenObj instanceof List)) return;

        for (Object childObj : (List<?>) childrenObj) {
            if (!(childObj instanceof Map)) continue;
            Map<?, ?> child = (Map<?, ?>) childObj;
            String childName = str(child.get("name"));
            String childMaster = nameToEngDocOid.get(childName);
            if (parentIter == null || childMaster == null) {
                log.warn("按 assemblyTree 构建装配成员跳过：parent={} child={}（parentIter={} childMaster={}）",
                        parentName, childName, parentIter, childMaster);
            }
            registerStructureLink(parentIter, childMaster,
                    nameToIterationOid.get(childName), childName,
                    parentIterations, linkKeys, memberLinks);
            collectStructureLinks(childObj, nameToIterationOid, nameToEngDocOid,
                    parentIterations, linkKeys, memberLinks);
        }
    }

    /** 登记一条装配成员链接（去重、排除自引用） */
    private boolean registerStructureLink(String parentIter,
                                          String childMaster,
                                          String childIter,
                                          String childName,
                                          Set<String> parentIterations,
                                          Set<String> linkKeys,
                                          List<String[]> memberLinks) {
        if (parentIter == null || parentIter.isEmpty()) return false;
        if (childMaster == null || childMaster.isEmpty()) return false;
        if (childIter != null && childIter.equals(parentIter)) return false;

        String key = parentIter + "|" + childMaster;
        if (!linkKeys.add(key)) return false;
        parentIterations.add(parentIter);
        memberLinks.add(new String[]{parentIter, childMaster, childIter, childName});
        return true;
    }

    /** 取工程文档最新版本迭代 oid */
    private String resolveIterationOid(String engDocOid) {
        try {
            Map<String, Object> detail = (Map<String, Object>)
                    softTypeInstanceService.get("ENG_DOCUMENT", engDocOid, Collections.emptyMap());
            if (detail != null) {
                String v = str(detail.get("iterationOid"));
                if (v != null && !v.isEmpty()) return v;
                Object it = detail.get("latestIteration");
                if (it instanceof Map) return str(((Map<?, ?>) it).get("oid"));
            }
        } catch (Exception e) {
            log.warn("读取工程文档迭代失败: {} - {}", engDocOid, e.getMessage());
        }
        return engDocOid;
    }

    /** 取工程文档最新版本的显示版本（如 A.1） */
    private String resolveIterationVersion(String engDocOid) {
        try {
            Map<String, Object> detail = (Map<String, Object>)
                    softTypeInstanceService.get("ENG_DOCUMENT", engDocOid, Collections.emptyMap());
            if (detail != null) {
                String v = str(detail.get("displayVersion"));
                if (v != null && !v.isEmpty()) return v;
                Object it = detail.get("latestIteration");
                if (it instanceof Map) return str(((Map<?, ?>) it).get("displayVersion"));
            }
        } catch (Exception e) {
            log.warn("读取工程文档版本失败: {} - {}", engDocOid, e.getMessage());
        }
        return null;
    }

    /** 把一个临时文件存入 CKFile 并返回 oid */
    private String storeAsCkFile(Path path, String tenantOid, FileStorageService.FileCategory category)
            throws IOException {
        String fileName = path.getFileName().toString();
        try (InputStream in = Files.newInputStream(path)) {
            FileStorageService.StoredFile stored = fileStorage.store(in, fileName, category, tenantOid);
            CKFile ckFile = new CKFile();
            ckFile.setOid(UUID.randomUUID().toString());
            ckFile.setSourceType(CKFile.SOURCE_LOCAL);
            ckFile.setFileName(fileName);
            ckFile.setFileSize(stored.getFileSize());
            ckFile.setStoragePath(stored.getStoragePath());
            ckFile.setDigest(sha256(path));
            ckFile.setTenantOid(tenantOid);
            ckFileService.create(ckFile);
            return ckFile.getOid();
        }
    }

    /** 安全解包：防 Zip Slip，限制数量与大小 */
    private void unzipSafely(InputStream in, Path targetDir) throws IOException {
        Path root = targetDir.toAbsolutePath().normalize();
        int count = 0;
        long total = 0;
        final int MAX_ENTRIES = 500;
        final long MAX_BYTES = 500L * 1024 * 1024;
        final long MAX_ENTRY_BYTES = 100L * 1024 * 1024;

        try (ZipInputStream zis = new ZipInputStream(in, StandardCharsets.UTF_8)) {
            ZipEntry entry;
            byte[] buf = new byte[8192];
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                if (++count > MAX_ENTRIES) throw new IOException("检入包文件数量超限");

                Path dest = targetDir.resolve(entry.getName()).normalize();
                if (!dest.toAbsolutePath().startsWith(root)) {
                    throw new IOException("检入包包含非法路径: " + entry.getName());
                }
                Files.createDirectories(dest.getParent());

                long entrySize = 0;
                try (OutputStream out = Files.newOutputStream(dest,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
                    int n;
                    while ((n = zis.read(buf)) > 0) {
                        entrySize += n;
                        total += n;
                        if (entrySize > MAX_ENTRY_BYTES || total > MAX_BYTES) {
                            throw new IOException("检入包解压大小超限");
                        }
                        out.write(buf, 0, n);
                    }
                }
            }
        }
    }

    private Path findFirst(Path dir, String... extensions) {
        if (!Files.isDirectory(dir)) return null;
        try (java.util.stream.Stream<Path> s = Files.list(dir)) {
            return s.filter(Files::isRegularFile)
                    .filter(p -> {
                        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        for (String ext : extensions) if (n.endsWith(ext)) return true;
                        return false;
                    })
                    .findFirst().orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    private String sha256(Path path) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            try (InputStream in = Files.newInputStream(path)) {
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            }
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xf, 16));
                sb.append(Character.forDigit(b & 0xf, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    /** 按 cadName > fileName > engDocName 的优先级，从租户内多条命中中取最合适的一条 */
    private java.util.Map<String, Object> pickBestMatch(
            java.util.List<java.util.Map<String, Object>> rows, String requested) {
        if (rows == null || requested == null || requested.isEmpty()) return null;
        String[] fields = {"cadName", "fileName", "engDocName"};
        for (boolean ignoreCase : new boolean[]{false, true}) {
            for (String field : fields) {
                for (java.util.Map<String, Object> row : rows) {
                    String value = str(row.get(field));
                    if (value == null) continue;
                    boolean hit = ignoreCase
                            ? value.toLowerCase(Locale.ROOT).equals(requested.toLowerCase(Locale.ROOT))
                            : value.equals(requested);
                    if (hit) return row;
                }
            }
        }
        return null;
    }

    /** 插件未给出 engDocOid 时，按模型名/文件名在整个租户内兜底反查已存在的工程数据 */
    private String resolveExistingEngDocOid(String modelName, String fileName, String tenantOid) {
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
        if (modelName != null && !modelName.trim().isEmpty()) names.add(modelName.trim());
        if (fileName != null && !fileName.trim().isEmpty()) {
            String file = fileName.trim();
            names.add(file);
            int dot = file.lastIndexOf('.');
            if (dot > 0) names.add(file.substring(0, dot));
        }
        for (String name : names) {
            java.util.List<java.util.Map<String, Object>> candidates =
                    engDocumentMapper.selectContainerByFileName(name, tenantOid);
            if (candidates == null || candidates.isEmpty()) continue;
            for (java.util.Map<String, Object> candidate : candidates) {
                String oid = str(candidate.get("engDocOid"));
                if (oid != null && !oid.isEmpty()) return oid;
            }
        }
        return null;
    }

    private void deleteRecursively(Path dir) {
        try (java.util.stream.Stream<Path> s = Files.walk(dir)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) { }
            });
        } catch (IOException ignored) { }
    }
}
