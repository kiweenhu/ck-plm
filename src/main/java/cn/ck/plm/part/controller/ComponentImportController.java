/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */
package cn.ck.plm.part.controller;

import cn.ck.plm.base.entity.CKFile;
import cn.ck.plm.base.entity.LifecycleStatus;
import cn.ck.plm.base.service.FileStorageService;
import cn.ck.plm.base.service.api.CKFileService;
import cn.ck.plm.base.service.api.LifecycleStatusService;
import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.base.util.UserContext;
import cn.ck.plm.cad.entity.CadVisualization;
import cn.ck.plm.cad.service.api.CadConvertService;
import cn.ck.plm.cls.entity.Classification;
import cn.ck.plm.document.entity.EngDocPartLink;
import cn.ck.plm.document.service.EngDocPartLinkService;
import cn.ck.plm.iam.dto.ApiResponse;
import cn.ck.plm.part.entity.PartIteration;
import cn.ck.plm.part.mapper.PartIterationMapper;
import cn.ck.plm.permission.model.Action;
import cn.ck.plm.permission.service.api.PermissionService;
import cn.ck.plm.resource.service.api.ResourceLibraryService;
import cn.ck.plm.softtype.dto.SoftTypeInstanceResult;
import cn.ck.plm.softtype.service.api.SoftTypeInstanceService;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 标准件 / 通用件批量导入。
 *
 * <p>一次提交两个文件：Excel 描述行 + CAD 文件 zip 包。Excel 里的「CAD描述文件名」
 * 指定该行使用 zip 包里的哪个文件；后端创建 Part（STD_PART / GEN_PART），
 * 再把该 CAD 文件登记为 THREE_D 工程数据，并用 EPM Build Rule 挂到零件迭代上。
 */
@RestController
@RequestMapping("/api/component-import")
public class ComponentImportController {

    private static final Logger log = LoggerFactory.getLogger(ComponentImportController.class);

    private final SoftTypeInstanceService softTypeInstanceService;
    private final EngDocPartLinkService engDocPartLinkService;
    private final FileStorageService fileStorage;
    private final CKFileService ckFileService;
    private final ResourceLibraryService resourceLibraryService;
    private final LifecycleStatusService lifecycleStatusService;
    private final PartIterationMapper partIterationMapper;
    private final CadConvertService cadConvertService;
    private final PermissionService permissionService;

    public ComponentImportController(SoftTypeInstanceService softTypeInstanceService,
                                     EngDocPartLinkService engDocPartLinkService,
                                     FileStorageService fileStorage,
                                     CKFileService ckFileService,
                                     ResourceLibraryService resourceLibraryService,
                                     LifecycleStatusService lifecycleStatusService,
                                     PartIterationMapper partIterationMapper,
                                     CadConvertService cadConvertService,
                                     PermissionService permissionService) {
        this.softTypeInstanceService = softTypeInstanceService;
        this.engDocPartLinkService = engDocPartLinkService;
        this.fileStorage = fileStorage;
        this.ckFileService = ckFileService;
        this.resourceLibraryService = resourceLibraryService;
        this.lifecycleStatusService = lifecycleStatusService;
        this.partIterationMapper = partIterationMapper;
        this.cadConvertService = cadConvertService;
        this.permissionService = permissionService;
    }

    /** 下载 Excel 模板（按标准件 / 通用件生成对应 sheet 名与示例）。 */
    @GetMapping("/template")
    public ResponseEntity<byte[]> template(@RequestParam(defaultValue = "STD_PART") String libCode)
            throws IOException {
        boolean general = "GEN_PART".equalsIgnoreCase(libCode);
        String sheetName = general ? "通用件导入" : "标准件导入";
        String fileName = (general ? "通用件导入模板.xlsx" : "标准件导入模板.xlsx");
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet(sheetName);
            String[] headers = {"编码*", "名称*", "分类", "描述", "CAD描述文件名*", "STEP文件名"};
            Row header = sheet.createRow(0);
            CellStyle headStyle = wb.createCellStyle();
            Font font = wb.createFont();
            font.setBold(true);
            headStyle.setFont(font);
            headStyle.setAlignment(HorizontalAlignment.CENTER);
            for (int i = 0; i < headers.length; i++) {
                Cell c = header.createCell(i);
                c.setCellValue(headers[i]);
                c.setCellStyle(headStyle);
                sheet.setColumnWidth(i, i == 3 ? 12000 : 7000);
            }
            Row sample = sheet.createRow(1);
            sample.createCell(0).setCellValue(general ? "GEN-EXAMPLE-001" : "STD-EXAMPLE-001");
            sample.createCell(1).setCellValue(general ? "通用件示例" : "标准件示例");
            sample.createCell(2).setCellValue("螺栓");
            sample.createCell(3).setCellValue("请在此填写规格 / 材质等描述");
            sample.createCell(4).setCellValue("example.prt");
            sample.createCell(5).setCellValue("example.stp");
            sheet.createFreezePane(0, 1);
            sheet.setAutoFilter(new org.apache.poi.ss.util.CellRangeAddress(0, 1, 0, headers.length - 1));

            Sheet notes = wb.createSheet("填写说明");
            notes.setColumnWidth(0, 24000);
            String[] lines = {
                    "1. 每一行对应一条标准件 / 通用件；带 * 的列必填。",
                    "2. 「分类」可填本资源库分类树中的分类编码、分类名称或分类 OID；留空时使用页面当前选中的分类。",
                    "3. 「CAD描述文件名」填写 zip 包内的文件名或相对路径，例如 part.stp 或 models/part.stp。",
                    "4. 「STEP文件名」可选；填写且 zip 中存在该 STEP 时，系统会用它生成轻量化模型与缩略图。",
                    "5. Excel 与 CAD zip 同时上传；每行按文件名在 zip 中查找对应文件。",
                    "6. 编码留空时由系统按编码规则生成；名称不能为空。",
                    "7. 导入后 CAD 文件登记为三维数模，并以 OWNER 关联到该零件。",
            };
            for (int i = 0; i < lines.length; i++) notes.createRow(i).createCell(0).setCellValue(lines[i]);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return excelResponse(out.toByteArray(), fileName);
        }
    }

    /** 批量导入。 */
    @PostMapping
    public ApiResponse<Map<String, Object>> importParts(
            @RequestParam(name = "libCode", defaultValue = "STD_PART") String libCode,
            @RequestParam(name = "containerOid") String containerOid,
            @RequestParam(name = "containerType", defaultValue = "CORP_RESOURCE") String containerType,
            @RequestParam(name = "stageOid", required = false) String stageOid,
            @RequestParam(name = "clsOid", required = false) String clsOid,
            @RequestParam(name = "excel") MultipartFile excel,
            @RequestParam(name = "zip") MultipartFile zip) {
        if (excel.isEmpty() || zip.isEmpty()) return ApiResponse.fail(400, "Excel 与 CAD zip 均不能为空");
        String typeCode = "GEN_PART".equalsIgnoreCase(libCode) ? "GEN_PART" : "STD_PART";
        if (!permissionService.canOnContainerType(containerOid, typeCode, Action.CREATE)) {
            return ApiResponse.fail(403, "没有权限在该容器中创建零件");
        }
        String tenantOid = TenantContext.get();
        List<Map<String, Object>> rows;
        Path tempDir = null;
        try {
            rows = readRows(excel.getInputStream());
            if (rows.isEmpty()) return ApiResponse.fail(400, "Excel 中没有可导入的数据行");
            tempDir = Files.createTempDirectory("component-import-");
            Map<String, Path> cadFiles = extractZip(zip.getInputStream(), tempDir);
            Map<String, String> categoryMap = buildCategoryMap(libCode);
            List<Map<String, Object>> success = new ArrayList<>();
            List<Map<String, Object>> errors = new ArrayList<>();
            for (int i = 0; i < rows.size(); i++) {
                Map<String, Object> row = rows.get(i);
                int excelRow = i + 2;
                try {
                    Map<String, Object> created = importOne(row, cadFiles, typeCode,
                            containerOid, containerType, stageOid, clsOid, categoryMap, tenantOid);
                    created.put("row", excelRow);
                    success.add(created);
                } catch (Exception e) {
                    Map<String, Object> err = new LinkedHashMap<>(row);
                    err.put("row", excelRow);
                    err.put("message", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                    errors.add(err);
                    log.warn("标准件/通用件导入第 {} 行失败: {}", excelRow, err.get("message"));
                }
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("total", rows.size());
            data.put("successCount", success.size());
            data.put("failCount", errors.size());
            data.put("success", success);
            data.put("errors", errors);
            return ApiResponse.ok(data);
        } catch (IllegalArgumentException e) {
            return ApiResponse.fail(400, e.getMessage());
        } catch (Exception e) {
            log.error("标准件/通用件导入失败", e);
            return ApiResponse.fail(500, "导入失败: " + e.getMessage());
        } finally {
            if (tempDir != null) deleteRecursively(tempDir);
        }
    }

    private Map<String, Object> importOne(Map<String, Object> row, Map<String, Path> cadFiles,
                                          String typeCode, String containerOid, String containerType,
                                          String stageOid, String clsOid, Map<String, String> categoryMap,
                                          String tenantOid) throws Exception {
        String number = str(row.get("编码"));
        String name = str(row.get("名称"));
        String category = str(row.get("分类"));
        String description = str(row.get("描述"));
        String cadFileName = str(row.get("CAD描述文件名"));
        String rowClsOid = (category == null || category.isEmpty())
                ? clsOid : resolveCategoryOid(category, categoryMap);
        if (name == null || name.isEmpty()) throw new IllegalArgumentException("名称不能为空");
        if (cadFileName == null || cadFileName.isEmpty()) throw new IllegalArgumentException("CAD描述文件名不能为空");
        Path cad = resolveCadFile(cadFiles, cadFileName);
        if (cad == null) throw new IllegalArgumentException("zip 包中找不到 CAD 文件: " + cadFileName);
        String stepFileName = str(row.get("STEP文件名"));
        Path step = stepFileName == null || stepFileName.isEmpty() ? null : resolveCadFile(cadFiles, stepFileName);
        if (stepFileName != null && !stepFileName.isEmpty() && step == null) {
            log.warn("Excel 指定 STEP 文件在 zip 中不存在，跳过轻量化: {}", stepFileName);
        }

        Map<String, Object> partBody = new LinkedHashMap<>();
        partBody.put("typeDefinitionCode", typeCode);
        partBody.put("containerOid", containerOid);
        partBody.put("containerType", containerType == null ? "CORP_RESOURCE" : containerType);
        partBody.put("stageOid", stageOid);
        partBody.put("folderOid", null);
        partBody.put("clsOid", rowClsOid);
        if (number != null && !number.isEmpty()) partBody.put("number", number);
        partBody.put("name", name);
        if (description != null && !description.isEmpty()) partBody.put("description", description);
        SoftTypeInstanceResult part = softTypeInstanceService.createForHost("PART", typeCode, partBody);
        if (part == null || part.getOid() == null) throw new IllegalStateException("创建零件失败");
        publishPartDirectly(part.getIterationOid());

        String ckfileOid = storeAsCkFile(cad, tenantOid);
        Map<String, Object> engBody = new LinkedHashMap<>();
        engBody.put("typeDefinitionCode", "THREE_D");
        engBody.put("name", name);
        engBody.put("containerOid", containerOid);
        engBody.put("containerType", containerType == null ? "CORP_RESOURCE" : containerType);
        engBody.put("ckfileOid", ckfileOid);
        engBody.put("cadName", cad.getFileName().toString());
        String stepCkfileOid = null;
        if (step != null) {
            stepCkfileOid = storeAsCkFile(step, tenantOid);
            engBody.put("stepCkfileOid", stepCkfileOid);
            engBody.put("stepFileName", step.getFileName().toString());
        }
        SoftTypeInstanceResult eng = softTypeInstanceService.create("THREE_D", engBody);

        CadVisualization visualization = null;
        String conversionError = null;
        if (stepCkfileOid != null && eng.getIterationOid() != null) {
            try {
                visualization = cadConvertService.submit(eng.getIterationOid(), stepCkfileOid);
            } catch (Exception e) {
                conversionError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                log.warn("导入提交轻量化失败: {} - {}", stepFileName, conversionError);
            }
        }

        if (part.getIterationOid() != null && eng.getOid() != null) {
            EngDocPartLink link = new EngDocPartLink();
            link.setPartIterationOid(part.getIterationOid());
            link.setEngDocumentOid(eng.getOid());
            link.setEngDocIterationOid(eng.getIterationOid());
            link.setAssocType(EngDocPartLink.ASSOC_OWNER);
            link.setLinkType(EngDocPartLink.LINK_THREE_D);
            link.setBuildStructure(true);
            link.setBuildAttribute(true);
            link.setBuildRepresentation(true);
            link.setPrimary(true);
            link.setAssocSource("IMPORT");
            engDocPartLinkService.create(link);
        } else {
            log.warn("导入后未建立工程数据关联: part={} eng={} partIter={}",
                    part.getOid(), eng.getOid(), part.getIterationOid());
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("partOid", part.getOid());
        out.put("number", part.getNumber());
        out.put("name", part.getName());
        out.put("clsOid", rowClsOid);
        out.put("category", category);
        out.put("engDocOid", eng.getOid());
        out.put("cadFileName", cad.getFileName().toString());
        out.put("stepFileName", step == null ? null : step.getFileName().toString());
        out.put("visualizationOid", visualization == null ? null : visualization.getOid());
        out.put("conversionStatus", visualization == null ? null : visualization.getStatus());
        out.put("conversionError", conversionError);
        return out;
    }

    private List<Map<String, Object>> readRows(InputStream in) throws IOException {
        List<Map<String, Object>> rows = new ArrayList<>();
        try (Workbook wb = new XSSFWorkbook(in)) {
            Sheet sheet = wb.getSheetAt(0);
            if (sheet.getPhysicalNumberOfRows() < 2) return rows;
            Row header = sheet.getRow(0);
            Map<Integer, String> columns = new LinkedHashMap<>();
            for (int i = 0; i < header.getLastCellNum(); i++) {
                String title = cellString(header.getCell(i)).trim();
                if (!title.isEmpty()) columns.put(i, title);
            }
            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) continue;
                Map<String, Object> item = new LinkedHashMap<>();
                for (Map.Entry<Integer, String> e : columns.entrySet()) {
                    item.put(e.getValue().replace("*", "").trim(), cellString(row.getCell(e.getKey())).trim());
                }
                boolean blank = item.values().stream().allMatch(v -> v == null || String.valueOf(v).isEmpty());
                if (!blank) rows.add(item);
            }
        }
        return rows;
    }

    private static String cellString(Cell cell) {
        if (cell == null) return "";
        return switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue();
            case NUMERIC -> {
                double v = cell.getNumericCellValue();
                yield v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
            }
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case FORMULA -> {
                try { yield cell.getStringCellValue(); } catch (Exception e) { yield ""; }
            }
            default -> "";
        };
    }

    /** 安全解包：保留 zip 内相对路径，限制条目数与大小。 */
    private Map<String, Path> extractZip(InputStream in, Path targetDir) throws IOException {
        Map<String, Path> files = new LinkedHashMap<>();
        try (ZipFile zip = zipFileFrom(in, targetDir)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            int count = 0;
            long total = 0;
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                if (++count > 500) throw new IllegalArgumentException("zip 条目过多（上限 500）");
                String name = entry.getName().replace('\\', '/');
                if (name.contains("..") || name.startsWith("/")) {
                    throw new IllegalArgumentException("zip 包含非法路径: " + entry.getName());
                }
                Path out = targetDir.resolve(name).normalize();
                if (!out.toAbsolutePath().startsWith(targetDir.toAbsolutePath())) {
                    throw new IllegalArgumentException("zip 路径越界: " + entry.getName());
                }
                Files.createDirectories(out.getParent());
                try (InputStream src = zip.getInputStream(entry)) {
                    Files.copy(src, out);
                }
                total += entry.getSize() > 0 ? entry.getSize() : Files.size(out);
                if (total > 500L * 1024 * 1024) throw new IllegalArgumentException("zip 解压后超过 500MB");
                files.put(name, out);
            }
        }
        return files;
    }

    private ZipFile zipFileFrom(InputStream in, Path targetDir) throws IOException {
        Path tmp = targetDir.resolve("_upload.zip");
        try (OutputStream out = Files.newOutputStream(tmp)) {
            in.transferTo(out);
        }
        return new ZipFile(tmp.toFile(), StandardCharsets.UTF_8);
    }

    /** 标准件 / 通用件入库不走流程：创建后直接把最新迭代置为「已发布」 */
    private void publishPartDirectly(String partIterationOid) {
        if (partIterationOid == null || partIterationOid.isEmpty()) {
            log.warn("导入零件未返回迭代 oid，无法直接置为已发布");
            return;
        }
        LifecycleStatus published = lifecycleStatusService.findByCode("PUBLISHED");
        if (published == null) {
            log.warn("未找到 PUBLISHED 生命周期状态，导入零件保持模板初始状态");
            return;
        }
        PartIteration iteration = partIterationMapper.selectByOid(partIterationOid);
        if (iteration == null) {
            log.warn("导入零件迭代不存在，无法置为已发布: {}", partIterationOid);
            return;
        }
        iteration.setStatus(published);
        partIterationMapper.update(iteration);
    }

    /** 把资源库绑定分类树展平成 编码/名称/OID → oid 的查找表 */
    private Map<String, String> buildCategoryMap(String libCode) {
        Map<String, String> map = new LinkedHashMap<>();
        collectCategories(resourceLibraryService.getCategoryTree(libCode), map);
        return map;
    }

    private void collectCategories(Classification node, Map<String, String> map) {
        if (node == null) return;
        putCategoryKey(map, node.getCode(), node.getOid());
        putCategoryKey(map, node.getDisplayName(), node.getOid());
        putCategoryKey(map, node.getOid(), node.getOid());
        if (node.getChildren() != null) {
            for (Classification child : node.getChildren()) collectCategories(child, map);
        }
    }

    private static void putCategoryKey(Map<String, String> map, String key, String oid) {
        if (key == null || key.trim().isEmpty() || oid == null) return;
        map.putIfAbsent(normalizeCategoryKey(key), oid);
    }

    private static String resolveCategoryOid(String category, Map<String, String> map) {
        String oid = map.get(normalizeCategoryKey(category));
        if (oid == null) {
            throw new IllegalArgumentException("分类不存在或未绑定到当前资源库: " + category);
        }
        return oid;
    }

    private static String normalizeCategoryKey(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static Path resolveCadFile(Map<String, Path> files, String requested) {
        String needle = requested.replace('\\', '/');
        Path direct = files.get(needle);
        if (direct != null) return direct;
        for (Map.Entry<String, Path> e : files.entrySet()) {
            if (e.getKey().equalsIgnoreCase(needle)) return e.getValue();
        }
        String base = needle.contains("/") ? needle.substring(needle.lastIndexOf('/') + 1) : needle;
        for (Map.Entry<String, Path> e : files.entrySet()) {
            String p = e.getKey();
            String pBase = p.contains("/") ? p.substring(p.lastIndexOf('/') + 1) : p;
            if (pBase.equalsIgnoreCase(base)) return e.getValue();
        }
        return null;
    }

    private String storeAsCkFile(Path path, String tenantOid) throws IOException {
        String fileName = path.getFileName().toString();
        try (InputStream in = Files.newInputStream(path)) {
            FileStorageService.StoredFile stored = fileStorage.store(in, fileName,
                    FileStorageService.FileCategory.CAD, tenantOid);
            CKFile ckFile = new CKFile();
            ckFile.setOid(UUID.randomUUID().toString());
            ckFile.setSourceType(CKFile.SOURCE_LOCAL);
            ckFile.setFileName(fileName);
            ckFile.setFileSize(stored.getFileSize());
            ckFile.setStoragePath(stored.getStoragePath());
            ckFile.setDigest(sha256(path));
            ckFile.setTenantOid(tenantOid);
            ckFile.setCreator(UserContext.get());
            ckFileService.create(ckFile);
            return ckFile.getOid();
        }
    }

    private static String sha256(Path path) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            try (InputStream in = Files.newInputStream(path)) {
                int n;
                while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static ResponseEntity<byte[]> excelResponse(byte[] bytes, String fileName) {
        String encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE,
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + encoded + "\"; filename*=UTF-8''" + encoded)
                .body(bytes);
    }

    private static void deleteRecursively(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (var paths = Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) { }
            });
        } catch (IOException ignored) { }
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value).trim();
    }
}
