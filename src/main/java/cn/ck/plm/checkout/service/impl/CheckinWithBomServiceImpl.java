/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 */
package cn.ck.plm.checkout.service.impl;

import cn.ck.plm.base.entity.CKFile;
import cn.ck.plm.base.service.FileStorageService;
import cn.ck.plm.base.service.api.CKFileService;
import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.ecad.dto.BomSyncItem;
import cn.ck.plm.ecad.dto.BomSyncResult;
import cn.ck.plm.ecad.entity.EcadSchematic;
import cn.ck.plm.ecad.entity.EcadSchematicIteration;
import cn.ck.plm.ecad.entity.EcadVisualization;
import cn.ck.plm.ecad.mapper.EcadSchematicMapper;
import cn.ck.plm.ecad.service.api.EcadSchematicService;
import cn.ck.plm.ecad.service.api.EcadVisualizationService;
import cn.ck.plm.ecad.service.impl.EcadEngDocSync;
import cn.ck.plm.ecad.service.impl.PcbaAssemblySync;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * ECAD 原理图检入事务：创建迭代/释放锁、保存 PDF 缩略图、同步 BOM 与文件夹归属。
 */
@Service
public class CheckinWithBomServiceImpl {

    private final EcadSchematicService schematicService;
    private final EcadSchematicMapper schematicMapper;
    private final EcadVisualizationService visualizationService;
    private final CKFileService ckFileService;
    private final FileStorageService fileStorage;
    private final ObjectMapper objectMapper;
    private final EcadEngDocSync engDocSync;
    private final PcbaAssemblySync pcbaAssemblySync;

    public CheckinWithBomServiceImpl(EcadSchematicService schematicService,
                                     EcadSchematicMapper schematicMapper,
                                     EcadVisualizationService visualizationService,
                                     CKFileService ckFileService,
                                     FileStorageService fileStorage,
                                     ObjectMapper objectMapper,
                                     EcadEngDocSync engDocSync,
                                     PcbaAssemblySync pcbaAssemblySync) {
        this.schematicService = schematicService;
        this.schematicMapper = schematicMapper;
        this.visualizationService = visualizationService;
        this.ckFileService = ckFileService;
        this.fileStorage = fileStorage;
        this.objectMapper = objectMapper;
        this.engDocSync = engDocSync;
        this.pcbaAssemblySync = pcbaAssemblySync;
    }

    /**
     * 在同一事务内完成检入、PDF 缩略图登记、原理图 HTML 浏览产物入库与 BOM 同步。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> checkinWithBom(String entityType, String entityOid,
                                               String bomJson, MultipartFile pdf,
                                               List<MultipartFile> htmlPages, String htmlManifest,
                                               String folderOid, String folderName,
                                               String user) throws IOException {
        if (!"ECAD_SCHEMATIC".equals(entityType)) {
            throw new IllegalArgumentException("不支持的实体类型: " + entityType);
        }
        if (entityOid == null || entityOid.isBlank()) {
            throw new IllegalArgumentException("entityOid 不能为空");
        }
        EcadSchematic schematic = schematicMapper.selectByOid(entityOid);
        if (schematic == null) {
            throw new IllegalArgumentException("原理图不存在: " + entityOid);
        }
        List<BomSyncItem> items = parseBom(bomJson);
        if (pdf == null || pdf.isEmpty()) {
            throw new IllegalArgumentException("PDF 缩略图不能为空");
        }

        EcadSchematicIteration iteration = schematicService.checkin(entityOid, user);
        BomSyncResult bomResult = schematicService.syncBom(entityOid, items, user);
        CKFile thumbnail = storeThumbnail(pdf, user);

        // 原理图 HTML 浏览产物：一次检入多页，每页一个 ck_file + 一条页记录
        EcadVisualization visualization = null;
        if (iteration != null && htmlPages != null && !htmlPages.isEmpty()) {
            visualization = visualizationService.storeHtmlPages(
                    entityOid, iteration.getOid(), htmlPages, htmlManifest, user);
        }

        if (folderOid != null && !folderOid.isBlank()) {
            schematic.setFolderOid(folderOid);
        }
        schematic.setThumbnailCkfileOid(thumbnail.getOid());
        schematic.setUpdater(user);
        schematic.setUpdatedAt(LocalDateTime.now());
        schematicMapper.update(schematic);

        // 文件夹归属随检入落定，工程数据侧需要跟着同步（检入时同步过一次，这里补最终状态）
        String engDocOid = engDocSync.sync(schematic, user);

        // 原理图首次检入 → 同名 PCBA +「关联原理图」关系；本次 BOM 直接挂到 PCBA 迭代下
        // （同一事务：PCBA / 元器件 / BOM 任一步失败，迭代与缩略图一起回滚）
        String pcbaOid = pcbaAssemblySync.sync(schematic, items, engDocOid, user);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("oid", entityOid);
        result.put("iterationOid", iteration != null ? iteration.getOid() : "");
        result.put("bomSync", bomResult);
        result.put("folderOid", schematic.getFolderOid());
        result.put("folderName", folderName == null ? "" : folderName);
        result.put("thumbnailCkfileOid", thumbnail.getOid());
        result.put("visualizationOid", visualization != null ? visualization.getOid() : "");
        result.put("htmlPageCount", visualization != null ? visualization.getSheetCount() : 0);
        // 本次自动创建/复用的 PCBA（前端据此提示"BOM 已挂到 PCBA xxxx"）
        result.put("pcbaOid", pcbaOid == null ? "" : pcbaOid);
        return result;
    }

    private List<BomSyncItem> parseBom(String bomJson) {
        if (bomJson == null || bomJson.isBlank()) {
            throw new IllegalArgumentException("BOM JSON 不能为空");
        }
        try {
            List<BomSyncItem> items = objectMapper.readValue(
                    bomJson, new TypeReference<List<BomSyncItem>>() {});
            if (items == null || items.isEmpty()) {
                throw new IllegalArgumentException("BOM 行不能为空");
            }
            return items;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("BOM JSON 解析失败: " + e.getMessage());
        }
    }

    private CKFile storeThumbnail(MultipartFile pdf, String user) throws IOException {
        String originalName = pdf.getOriginalFilename() != null
                ? pdf.getOriginalFilename() : "schematic.pdf";
        FileStorageService.StoredFile stored = fileStorage.store(
                pdf.getInputStream(), originalName, FileStorageService.FileCategory.CAD,
                TenantContext.get());

        CKFile ckFile = new CKFile();
        ckFile.setOid(UUID.randomUUID().toString());
        ckFile.setSourceType(CKFile.SOURCE_LOCAL);
        ckFile.setSourceUrl(stored.getStoragePath());
        ckFile.setFileName(originalName);
        ckFile.setFileSize(stored.getFileSize());
        ckFile.setStoragePath(stored.getStoragePath());
        String contentType = pdf.getContentType();
        ckFile.setMimeType(contentType != null && !contentType.isBlank()
                ? contentType : "application/pdf");
        ckFile.setTenantOid(TenantContext.get());
        ckFile.setCreator(user);
        ckFile.setUpdater(user);
        return ckFileService.create(ckFile);
    }
}
