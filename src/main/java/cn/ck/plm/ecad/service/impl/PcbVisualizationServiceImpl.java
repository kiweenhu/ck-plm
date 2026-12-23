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
import cn.ck.plm.document.entity.EngineeringDocumentIteration;
import cn.ck.plm.document.service.api.EngineeringDocumentService;
import cn.ck.plm.ecad.entity.PcbVisualization;
import cn.ck.plm.ecad.mapper.PcbVisualizationMapper;
import cn.ck.plm.ecad.service.api.PcbVisualizationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * {@link PcbVisualizationService} 的实现。
 *
 * <p>IPC-2581 与 PDF 预览文件走与机械/图纸轻量化相同的堆栈：{@code FileCategory.CAD} + {@code ck_file}，
 * 下载、权限、清理逻辑无需为新格式再开一套。
 */
@Service
public class PcbVisualizationServiceImpl implements PcbVisualizationService {

    private static final Logger log = LoggerFactory.getLogger(PcbVisualizationServiceImpl.class);

    /** 生成器标识：Cadence ipc2581_out 导出 + pdf_out 导出 */
    private static final String GENERATOR_VERSION = "cadence-ipc2581_out+pdf_out/1";

    private static final String FORMAT_IPC2581 = "IPC-2581";

    private final PcbVisualizationMapper visualizationMapper;
    private final EngineeringDocumentService engDocumentService;
    private final CKFileService ckFileService;
    private final FileStorageService fileStorage;

    public PcbVisualizationServiceImpl(PcbVisualizationMapper visualizationMapper,
                                       EngineeringDocumentService engDocumentService,
                                       CKFileService ckFileService,
                                       FileStorageService fileStorage) {
        this.visualizationMapper = visualizationMapper;
        this.engDocumentService = engDocumentService;
        this.ckFileService = ckFileService;
        this.fileStorage = fileStorage;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PcbVisualization storeArtifacts(String engDocumentOid, String iterationOid,
                                           MultipartFile file, MultipartFile pdf, String user) throws IOException {
        String docOid = trim(engDocumentOid);
        if (docOid.isEmpty()) {
            throw new IllegalArgumentException("缺少 engDocumentOid");
        }
        boolean hasIpc = file != null && !file.isEmpty();
        boolean hasPdf = pdf != null && !pdf.isEmpty();
        if (!hasIpc && !hasPdf) {
            throw new IllegalArgumentException("IPC-2581 与 PDF 至少需要上传一个");
        }

        String iterOid = trim(iterationOid);
        EngineeringDocumentIteration iteration = iterOid.isEmpty()
                ? engDocumentService.findLatestIteration(docOid)
                : engDocumentService.findIterationByOid(iterOid);
        if (iteration == null) {
            throw new IllegalArgumentException("工程数据迭代不存在: " + (iterOid.isEmpty() ? docOid : iterOid));
        }
        if (!docOid.equals(iteration.getMasterOid())) {
            throw new IllegalArgumentException("迭代不属于该工程数据: " + iteration.getOid());
        }
        iterOid = iteration.getOid();

        CKFile ipcCkfile = null;
        if (hasIpc) {
            String ipcName = trim(file.getOriginalFilename());
            if (ipcName.isEmpty()) {
                ipcName = "layout_ipc2581.xml";
            }
            ipcCkfile = storeFile(file, ipcName, "application/xml", user);
        }
        CKFile pdfCkfile = null;
        if (hasPdf) {
            String pdfName = trim(pdf.getOriginalFilename());
            if (pdfName.isEmpty()) {
                pdfName = "layout.pdf";
            }
            pdfCkfile = storeFile(pdf, pdfName, "application/pdf", user);
        }

        // 同一迭代只保留一份：先删旧头，再写入
        visualizationMapper.deleteByIterationOid(iterOid);

        PcbVisualization visualization = new PcbVisualization();
        visualization.setOid(UUID.randomUUID().toString());
        visualization.setEngDocumentOid(docOid);
        visualization.setIterationOid(iterOid);
        visualization.setFormat(FORMAT_IPC2581);
        if (ipcCkfile != null) {
            visualization.setFileCkfileOid(ipcCkfile.getOid());
            visualization.setFileName(ipcCkfile.getFileName());
            visualization.setFileSize(ipcCkfile.getFileSize());
        }
        if (pdfCkfile != null) {
            visualization.setPdfCkfileOid(pdfCkfile.getOid());
            if (ipcCkfile == null) {
                visualization.setFileName(pdfCkfile.getFileName());
                visualization.setFileSize(pdfCkfile.getFileSize());
            }
        }
        visualization.setStatus("SUCCESS");
        visualization.setGeneratorVersion(GENERATOR_VERSION);
        visualization.setTenantOid(TenantContext.get());
        visualization.setCreator(user);
        visualization.setUpdater(user);
        visualization.setCreatedAt(LocalDateTime.now());
        visualization.setUpdatedAt(LocalDateTime.now());
        visualizationMapper.insert(visualization);

        log.info("PCB 检入衍生文件已登记: engDocument={} iteration={} ipc={} pdf={}",
                docOid, iterOid,
                ipcCkfile != null ? ipcCkfile.getOid() : "",
                pdfCkfile != null ? pdfCkfile.getOid() : "");
        return visualization;
    }

    @Override
    public PcbVisualization getLatestByEngDocument(String engDocumentOid) {
        String docOid = trim(engDocumentOid);
        return docOid.isEmpty() ? null : visualizationMapper.selectLatestByEngDocument(docOid);
    }

    @Override
    public PcbVisualization getByOid(String oid) {
        String id = trim(oid);
        return id.isEmpty() ? null : visualizationMapper.selectByOid(id);
    }

    private CKFile storeFile(MultipartFile file, String fileName, String mimeType, String user) throws IOException {
        String tenantOid = TenantContext.get();
        FileStorageService.StoredFile stored = fileStorage.store(
                file.getInputStream(), fileName,
                FileStorageService.FileCategory.CAD, tenantOid);
        trackRollbackCleanup(stored.getStoragePath(), tenantOid);

        CKFile ckFile = new CKFile();
        ckFile.setOid(UUID.randomUUID().toString());
        ckFile.setSourceType(CKFile.SOURCE_LOCAL);
        ckFile.setSourceUrl(stored.getStoragePath());
        ckFile.setFileName(fileName);
        ckFile.setFileSize(stored.getFileSize());
        ckFile.setStoragePath(stored.getStoragePath());
        ckFile.setMimeType(mimeType);
        ckFile.setTenantOid(tenantOid);
        ckFile.setCreator(user);
        ckFile.setUpdater(user);
        return ckFileService.create(ckFile);
    }

    /** 事务回滚时清理已落盘的 IPC-2581/PDF 文件，避免数据库回滚后留下孤儿文件 */
    private void trackRollbackCleanup(String storagePath, String tenantOid) {
        if (storagePath == null || storagePath.isEmpty()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == TransactionSynchronization.STATUS_COMMITTED) {
                    return;
                }
                try {
                    Path path = fileStorage.resolvePath(storagePath, tenantOid);
                    if (path != null) {
                        Files.deleteIfExists(path);
                    }
                } catch (Exception e) {
                    log.warn("回滚清理 PCB 衍生文件失败: path={}, error={}", storagePath, e.getMessage());
                }
            }
        });
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
