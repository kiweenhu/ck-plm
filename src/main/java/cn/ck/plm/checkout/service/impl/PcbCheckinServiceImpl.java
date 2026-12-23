/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.checkout.service.impl;

import cn.ck.plm.base.entity.CKFile;
import cn.ck.plm.base.entity.UserActivity;
import cn.ck.plm.base.mapper.UserActivityMapper;
import cn.ck.plm.base.service.FileStorageService;
import cn.ck.plm.base.service.api.CKFileService;
import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.base.util.UserContext;
import cn.ck.plm.document.entity.EngDocPartLink;
import cn.ck.plm.document.entity.EngineeringDocument;
import cn.ck.plm.document.entity.EngineeringDocumentIteration;
import cn.ck.plm.document.mapper.EngineeringDocumentIterationMapper;
import cn.ck.plm.document.service.EngDocPartLinkService;
import cn.ck.plm.document.service.api.EngineeringDocumentService;
import cn.ck.plm.ecad.entity.PcbVisualization;
import cn.ck.plm.ecad.service.api.PcbVisualizationService;
import cn.ck.plm.part.entity.PartIteration;
import cn.ck.plm.part.mapper.PartIterationMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * PCB 布局图（PCB_LAYOUT）检入事务：
 * 首次检入直接创建工程数据与初始迭代 A.1（绑定 .brd 主文件、登记 IPC-2581/PDF、可建 PCBA 关联），
 * 不再走「创建空对象后再检出」的两步流程，因此不会产生没有文件的 A.1 占位版本；
 * 已检出修改的检入直接复用当前检出工作副本并解锁，不会额外再派生新迭代。
 *
 * <p>所有数据库写入都在本方法的单个事务内完成，任一步失败整体回滚（磁盘文件同步清理）。
 */
@Service
public class PcbCheckinServiceImpl {

    private static final Logger log = LoggerFactory.getLogger(PcbCheckinServiceImpl.class);

    /** 工程数据软类型：PCB 布局图 */
    private static final String TYPE_DEF_CODE = "PCB_LAYOUT";

    /** 关联类型：内容 */
    private static final String ASSOC_CONTENT = "CONTENT";

    /** 关系类型：PCB 布局图 */
    private static final String LINK_PCB_LAYOUT = "PCB_LAYOUT";

    private final EngineeringDocumentService engDocumentService;
    private final EngineeringDocumentIterationMapper iterationMapper;
    private final PcbVisualizationService pcbVisualizationService;
    private final EngDocPartLinkService engDocPartLinkService;
    private final PartIterationMapper partIterationMapper;
    private final CKFileService ckFileService;
    private final FileStorageService fileStorage;
    private final UserActivityMapper activityMapper;

    public PcbCheckinServiceImpl(EngineeringDocumentService engDocumentService,
                                 EngineeringDocumentIterationMapper iterationMapper,
                                 PcbVisualizationService pcbVisualizationService,
                                 EngDocPartLinkService engDocPartLinkService,
                                 PartIterationMapper partIterationMapper,
                                 CKFileService ckFileService,
                                 FileStorageService fileStorage,
                                 UserActivityMapper activityMapper) {
        this.engDocumentService = engDocumentService;
        this.iterationMapper = iterationMapper;
        this.pcbVisualizationService = pcbVisualizationService;
        this.engDocPartLinkService = engDocPartLinkService;
        this.partIterationMapper = partIterationMapper;
        this.ckFileService = ckFileService;
        this.fileStorage = fileStorage;
        this.activityMapper = activityMapper;
    }

    /**
     * 原子检入 PCB 布局图。
     *
     * <p>engDocumentOid 为空 = 首次检入：创建 PCB_LAYOUT 工程数据 + 初始迭代 A.1，
     * 直接把本次 .brd 绑定到 A.1 上并登记派生文件/PCBA 关联（不再额外派生 A.2）。
     * engDocumentOid 非空 = 修改检入：校验当前用户是检出人，把本次文件写入已检出的
     * 最新迭代并解锁（不再额外派生新版本）。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> checkinPcb(String engDocumentOid, String name, String description,
                                          String containerOid, String containerType,
                                          String stageOid, String folderOid,
                                          String cadName, String cadType, String cadTool,
                                          String pcbaOid,
                                          MultipartFile brd, MultipartFile ipc, MultipartFile pdf,
                                          String user) throws IOException {
        if (brd == null || brd.isEmpty()) {
            throw new IllegalArgumentException("BRD 主文件不能为空");
        }
        String tenantOid = TenantContext.get();
        String operator = firstNonEmpty(trim(user), trim(UserContext.get()), "system");
        String oid = trim(engDocumentOid);
        String brdName = trim(brd.getOriginalFilename());
        String designName = firstNonEmpty(trim(name), trim(cadName),
                stripExtension(brdName), "PCB");

        EngineeringDocument document;
        EngineeringDocumentIteration iteration;
        boolean created;

        if (oid.isEmpty()) {
            CKFile brdFile = storeBrdFile(brd, designName, tenantOid, operator);
            EngineeringDocument doc = new EngineeringDocument();
            doc.setTypeDefinitionCode(TYPE_DEF_CODE);
            doc.setName(designName);
            String desc = trim(description);
            if (!desc.isEmpty()) {
                doc.setDescription(desc);
            }
            doc.setContainerOid(normalizeOid(containerOid));
            doc.setContainerType(trimToNull(containerType));
            doc.setStageOid(normalizeOid(stageOid));
            doc.setFolderOid(normalizeOid(folderOid));
            doc.setTenantOid(tenantOid);
            doc.setCreator(operator);
            doc.setUpdater(operator);

            String cadNameValue = firstNonEmpty(trim(cadName), designName);
            String cadTypeValue = firstNonEmpty(trim(cadType), "BRD");
            String cadToolValue = firstNonEmpty(trim(cadTool), "Cadence Allegro");
            document = engDocumentService.create(
                    doc, brdFile.getOid(), null, cadNameValue, cadTypeValue, cadToolValue);
            iteration = engDocumentService.findLatestIteration(document.getOid());
            if (iteration == null) {
                throw new IllegalStateException("创建 PCB 对象后未找到初始迭代: " + document.getOid());
            }
            created = true;
        } else {
            document = engDocumentService.findByOid(oid);
            if (document == null) {
                throw new IllegalArgumentException("工程数据不存在: " + oid);
            }
            if (document.getTypeDefinitionCode() != null
                    && !TYPE_DEF_CODE.equalsIgnoreCase(document.getTypeDefinitionCode().trim())) {
                throw new IllegalArgumentException(
                        "仅支持 " + TYPE_DEF_CODE + " 工程数据: " + document.getTypeDefinitionCode());
            }
            EngineeringDocumentIteration latest = engDocumentService.findLatestIteration(oid);
            if (latest == null) {
                throw new IllegalStateException("工程数据没有可用版本: " + oid);
            }
            if (!latest.isCheckedOut()) {
                throw new IllegalStateException("该工程数据未被检出，请先检出后再检入: " + oid);
            }
            if (!operator.equals(latest.getCheckedOutBy())) {
                throw new IllegalStateException("只有检出人 " + latest.getCheckedOutBy() + " 才能检入");
            }

            CKFile brdFile = storeBrdFile(brd, designName, tenantOid, operator);
            latest.setCkfileOid(brdFile.getOid());
            String cn = trim(cadName);
            if (!cn.isEmpty()) {
                latest.setCadName(cn);
            }
            String ct = trim(cadType);
            if (!ct.isEmpty()) {
                latest.setCadType(ct);
            }
            String ctool = trim(cadTool);
            if (!ctool.isEmpty()) {
                latest.setCadTool(ctool);
            }
            // 解除检出锁：将当前工作副本保存为正式版本（不再额外生成新迭代）
            latest.setCheckedOut(false);
            latest.setCheckedOutBy(null);
            latest.setCheckedOutComment(null);
            latest.setCheckedOutAt(null);
            latest.setUpdater(operator);
            latest.setUpdatedAt(LocalDateTime.now());
            iterationMapper.update(latest);
            iteration = latest;
            created = false;
        }

        boolean hasIpc = ipc != null && !ipc.isEmpty();
        boolean hasPdf = pdf != null && !pdf.isEmpty();
        PcbVisualization visualization = null;
        if (hasIpc || hasPdf) {
            visualization = pcbVisualizationService.storeArtifacts(
                    document.getOid(), iteration.getOid(),
                    hasIpc ? ipc : null, hasPdf ? pdf : null, operator);
        }

        String linkedPcbaOid = "";
        String pcba = trim(pcbaOid);
        if (!pcba.isEmpty()) {
            PartIteration partIteration = partIterationMapper.selectLatestByMasterOid(pcba);
            if (partIteration == null) {
                partIteration = partIterationMapper.selectByOid(pcba);
            }
            if (partIteration == null) {
                throw new IllegalArgumentException("PCBA 不存在或没有可用版本: " + pcba);
            }
            EngDocPartLink link = new EngDocPartLink();
            link.setPartIterationOid(partIteration.getOid());
            link.setEngDocumentOid(document.getOid());
            link.setEngDocIterationOid(iteration.getOid());
            link.setAssocType(ASSOC_CONTENT);
            link.setLinkType(LINK_PCB_LAYOUT);
            link.setAssocSource("DERIVED");
            engDocPartLinkService.create(link);
            linkedPcbaOid = pcba;
        }

        if (created) {
            recordActivity(operator, "创建工程数据", document);
        }
        recordActivity(operator, "检入工程数据", document);

        log.info("PCB 检入事务完成: oid={}, number={}, version={}, created={}, iterationOid={}, vis={}, pcba={}, user={}",
                document.getOid(), document.getNumber(), iteration.getDisplayVersion(), created,
                iteration.getOid(), visualization != null ? visualization.getOid() : "",
                linkedPcbaOid, operator);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("oid", document.getOid());
        result.put("number", document.getNumber());
        result.put("name", document.getName());
        result.put("iterationOid", iteration.getOid());
        result.put("displayVersion", iteration.getDisplayVersion());
        result.put("revision", iteration.getRevision());
        result.put("iteration", iteration.getIteration());
        result.put("created", created);
        result.put("ckfileOid", iteration.getCkfileOid());
        result.put("visualizationOid", visualization != null ? visualization.getOid() : "");
        result.put("pdfCkfileOid", visualization != null && visualization.getPdfCkfileOid() != null
                ? visualization.getPdfCkfileOid() : "");
        result.put("pcbaOid", linkedPcbaOid);
        return result;
    }

    /** 保存 .brd 主文件并写入 ck_file（含 SHA-256 摘要，供插件下次增量比对） */
    private CKFile storeBrdFile(MultipartFile brd, String designName, String tenantOid,
                                String user) throws IOException {
        String originalName = trim(brd.getOriginalFilename());
        if (originalName.isEmpty()) {
            originalName = (designName != null && !designName.isEmpty() ? designName : "board") + ".brd";
        }
        FileStorageService.StoredFile stored = fileStorage.store(
                brd.getInputStream(), originalName, FileStorageService.FileCategory.FILES, tenantOid);
        trackRollbackCleanup(stored.getStoragePath(), tenantOid);

        CKFile ckFile = new CKFile();
        ckFile.setOid(UUID.randomUUID().toString());
        ckFile.setSourceType(CKFile.SOURCE_LOCAL);
        ckFile.setSourceUrl(stored.getStoragePath());
        ckFile.setFileName(originalName);
        ckFile.setFileSize(stored.getFileSize());
        ckFile.setStoragePath(stored.getStoragePath());
        String mime = trim(brd.getContentType());
        ckFile.setMimeType(mime.isEmpty() ? "application/octet-stream" : mime);
        ckFile.setDigest(sha256Of(brd));
        ckFile.setTenantOid(tenantOid);
        ckFile.setCreator(user);
        ckFile.setUpdater(user);
        ckFile.setCreatedAt(LocalDateTime.now());
        ckFile.setUpdatedAt(LocalDateTime.now());
        return ckFileService.create(ckFile);
    }

    /** 事务回滚时清理已落盘的本地文件，避免数据库回滚后留下孤儿文件 */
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
                    log.warn("回滚清理 BRD 文件失败: path={}, error={}", storagePath, e.getMessage());
                }
            }
        });
    }

    /** 计算上传文件的 SHA-256（64 位小写 hex）；失败返回 null，不阻断上传 */
    private static String sha256Of(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xf, 16));
                sb.append(Character.forDigit(b & 0xf, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            log.warn("计算 BRD 文件摘要失败: {}", e.getMessage());
            return null;
        }
    }

    /** 记录操作日志（失败不阻断业务） */
    private void recordActivity(String user, String actionDesc, EngineeringDocument doc) {
        try {
            UserActivity activity = new UserActivity();
            activity.setOid(UUID.randomUUID().toString());
            activity.setUserOid(user);
            activity.setActivityType("OPERATION");
            activity.setActionDesc(actionDesc);
            activity.setTargetName((doc.getNumber() != null ? doc.getNumber() + " " : "") + doc.getName());
            activity.setTargetType("工程数据");
            activity.setTargetPath("/resource");
            activity.setResult("SUCCESS");
            activity.setCreator(user);
            activity.setUpdater(user);
            activityMapper.insert(activity);
        } catch (Exception e) {
            log.warn("记录操作日志失败[{}]: {}", actionDesc, e.getMessage());
        }
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static String trimToNull(String value) {
        String s = trim(value);
        return s.isEmpty() ? null : s;
    }

    private static String normalizeOid(String oid) {
        String s = trim(oid);
        return s.isEmpty() ? null : s;
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (value != null) {
                String s = value.trim();
                if (!s.isEmpty()) {
                    return s;
                }
            }
        }
        return "";
    }

    private static String stripExtension(String fileName) {
        if (fileName == null) {
            return "";
        }
        String base = fileName.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) {
            base = base.substring(slash + 1);
        }
        int dot = base.lastIndexOf('.');
        return dot > 0 ? base.substring(0, dot) : base;
    }
}
