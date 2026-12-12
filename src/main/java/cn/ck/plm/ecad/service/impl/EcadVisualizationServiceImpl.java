/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu
 */

package cn.ck.plm.ecad.service.impl;

import cn.ck.plm.base.entity.CKFile;
import cn.ck.plm.base.service.FileStorageService;
import cn.ck.plm.base.service.api.CKFileService;
import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.ecad.entity.EcadVisualization;
import cn.ck.plm.ecad.entity.EcadVisualizationPage;
import cn.ck.plm.ecad.mapper.EcadVisualizationMapper;
import cn.ck.plm.ecad.service.api.EcadVisualizationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * {@link EcadVisualizationService} 的实现。
 *
 * <p>产物与缩略图走同一条存储通道：{@code FileCategory.CAD} + {@code ck_file}，
 * 因此下载、权限、清理逻辑无需为新格式再开一套。
 */
@Service
public class EcadVisualizationServiceImpl implements EcadVisualizationService {

    private static final Logger log = LoggerFactory.getLogger(EcadVisualizationServiceImpl.class);

    /** 生成器标识：Capture 端 Ghostscript SVG → 内联 HTML */
    private static final String GENERATOR_VERSION = "capture-gs-svg/1";

    private final EcadVisualizationMapper visualizationMapper;
    private final CKFileService ckFileService;
    private final FileStorageService fileStorage;
    private final ObjectMapper objectMapper;

    public EcadVisualizationServiceImpl(EcadVisualizationMapper visualizationMapper,
                                        CKFileService ckFileService,
                                        FileStorageService fileStorage,
                                        ObjectMapper objectMapper) {
        this.visualizationMapper = visualizationMapper;
        this.ckFileService = ckFileService;
        this.fileStorage = fileStorage;
        this.objectMapper = objectMapper;
    }

    @Override
    public EcadVisualization storeHtmlPages(String schematicOid, String iterationOid,
                                            List<MultipartFile> pages, String manifestJson,
                                            String user) throws IOException {
        if (pages == null || pages.isEmpty()) {
            return null;
        }

        // 同一迭代只保留一份：先清旧页与旧头，再写入
        visualizationMapper.deletePagesByIteration(iterationOid);
        visualizationMapper.deleteByIterationOid(iterationOid);

        List<String[]> meta = parseManifest(manifestJson, pages);

        EcadVisualization visualization = new EcadVisualization();
        visualization.setSchematicOid(schematicOid);
        visualization.setIterationOid(iterationOid);
        visualization.setStatus("SUCCESS");
        visualization.setSheetCount(pages.size());
        visualization.setGeneratorVersion(GENERATOR_VERSION);
        visualization.setTenantOid(TenantContext.get());
        visualization.setCreator(user);
        visualization.setUpdater(user);
        visualization.setCreatedAt(LocalDateTime.now());
        visualization.setUpdatedAt(LocalDateTime.now());

        String entryCkfileOid = null;
        List<EcadVisualizationPage> pageRows = new ArrayList<>();
        for (int i = 0; i < pages.size(); i++) {
            MultipartFile part = pages.get(i);
            String fileName = i < meta.size() ? meta.get(i)[1] : defaultFileName(i);
            String sheetName = i < meta.size() ? meta.get(i)[2] : defaultSheetName(i);

            CKFile ckFile = storeHtml(part, fileName, user);
            EcadVisualizationPage row = new EcadVisualizationPage();
            row.setVisualizationOid(visualization.getOid());
            row.setSheetIndex(i + 1);
            row.setSheetName(sheetName);
            row.setCkfileOid(ckFile.getOid());
            row.setFileName(fileName);
            row.setFileSize(ckFile.getFileSize());
            row.setTenantOid(TenantContext.get());
            row.setCreatedAt(LocalDateTime.now());
            pageRows.add(row);
            if (entryCkfileOid == null) {
                entryCkfileOid = ckFile.getOid();
            }
        }
        visualization.setEntryCkfileOid(entryCkfileOid);

        visualizationMapper.insert(visualization);
        for (EcadVisualizationPage row : pageRows) {
            visualizationMapper.insertPage(row);
        }
        log.info("原理图浏览产物已登记: schematic={} iteration={} pages={}",
                schematicOid, iterationOid, pageRows.size());
        return visualization;
    }

    @Override
    public EcadVisualization getLatestBySchematic(String schematicOid) {
        return visualizationMapper.selectLatestBySchematic(schematicOid);
    }

    @Override
    public EcadVisualization getByOid(String oid) {
        return visualizationMapper.selectByOid(oid);
    }

    @Override
    public List<EcadVisualizationPage> listPages(String visualizationOid) {
        return visualizationMapper.selectPages(visualizationOid);
    }

    private CKFile storeHtml(MultipartFile part, String fileName, String user) throws IOException {
        FileStorageService.StoredFile stored = fileStorage.store(
                part.getInputStream(), fileName,
                FileStorageService.FileCategory.CAD, TenantContext.get());

        CKFile ckFile = new CKFile();
        ckFile.setOid(UUID.randomUUID().toString());
        ckFile.setSourceType(CKFile.SOURCE_LOCAL);
        ckFile.setSourceUrl(stored.getStoragePath());
        ckFile.setFileName(fileName);
        ckFile.setFileSize(stored.getFileSize());
        ckFile.setStoragePath(stored.getStoragePath());
        ckFile.setMimeType("text/html");
        ckFile.setTenantOid(TenantContext.get());
        ckFile.setCreator(user);
        ckFile.setUpdater(user);
        return ckFileService.create(ckFile);
    }

    /**
     * 解析页清单。期望格式（客户端生成）：
     * {@code [{"index":1,"name":"Sheet-01","fileName":"sheet-001.html"}, ...]}
     *
     * <p>返回三元组 [index, fileName, sheetName]；清单缺失或条数对不上时按上传顺序兜底，
     * 保证服务端不会因为清单不规范而丢页。
     */
    private List<String[]> parseManifest(String manifestJson, List<MultipartFile> pages) {
        List<String[]> meta = new ArrayList<>();
        if (manifestJson != null && !manifestJson.isBlank()) {
            try {
                JsonNode root = objectMapper.readTree(manifestJson);
                if (root.isArray()) {
                    int i = 0;
                    for (JsonNode node : root) {
                        String fileName = text(node, "fileName");
                        if (fileName.isBlank()) { fileName = defaultFileName(i); }
                        String name = text(node, "name");
                        if (name.isBlank()) { name = defaultSheetName(i); }
                        meta.add(new String[]{String.valueOf(i + 1), fileName, name});
                        i++;
                    }
                }
            } catch (Exception e) {
                log.warn("HTML 页清单解析失败，按上传顺序兜底: {}", e.getMessage());
                meta.clear();
            }
        }
        if (meta.size() != pages.size()) {
            meta.clear();
            for (int i = 0; i < pages.size(); i++) {
                String uploaded = pages.get(i).getOriginalFilename();
                String fileName = (uploaded == null || uploaded.isBlank())
                        ? defaultFileName(i) : uploaded;
                meta.add(new String[]{String.valueOf(i + 1), fileName, defaultSheetName(i)});
            }
        }
        return meta;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? "" : value.asText("").trim();
    }

    private String defaultFileName(int zeroBasedIndex) {
        return String.format("sheet-%03d.html", zeroBasedIndex + 1);
    }

    private String defaultSheetName(int zeroBasedIndex) {
        return String.format("Sheet-%02d", zeroBasedIndex + 1);
    }
}
