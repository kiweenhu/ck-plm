/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.base.service;

import cn.ck.plm.base.entity.CKFile;
import cn.ck.plm.base.service.api.CKFileService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 文件缩略图服务 —— 把「不能直接当图片显示」的源文件渲染成 PNG 缩略图。
 *
 * <p>当前场景：原理图检入上传的是 CAD 工具导出的 PDF，列表里要显示缩略图，
 * 但浏览器不能把 {@code application/pdf} 当 {@code <img>} 渲染。这里用 PDFBox
 * 取首页渲染为 PNG，作为独立 {@code ck_file} 落盘，并把「源文件 → 缩略图」的
 * 对应关系记在 {@code ck_file_thumbnail}，同一份 PDF 只渲染一次。
 *
 * <p>渲染失败一律返回 {@code null}（列表退回占位图），不阻断查询。
 */
@Service
public class PdfThumbnailService {

    private static final Logger log = LoggerFactory.getLogger(PdfThumbnailService.class);

    /** 缩略图最长边（像素）：列表按 48×48 展示，256 足够高分屏使用 */
    private static final int MAX_EDGE = 256;
    /** 页面过宽时 scale 下限，避免细线被渲染成一片空白 */
    private static final float MIN_SCALE = 0.1f;
    private static final String MIME_PDF = "application/pdf";
    private static final String MIME_PNG = "image/png";

    private final JdbcTemplate jdbcTemplate;
    private final FileStorageService fileStorage;
    private final CKFileService ckFileService;

    /** 同一源文件的并发首次渲染只做一次 */
    private final ConcurrentHashMap<String, Object> renderLocks = new ConcurrentHashMap<>();

    public PdfThumbnailService(JdbcTemplate jdbcTemplate,
                               FileStorageService fileStorage,
                               CKFileService ckFileService) {
        this.jdbcTemplate = jdbcTemplate;
        this.fileStorage = fileStorage;
        this.ckFileService = ckFileService;
    }

    /**
     * 返回可供 {@code <img>} 直接显示的缩略图文件 oid。
     *
     * <p>源文件本身是图片时返回它自己；PDF 则渲染首页并缓存；其它类型返回 null。
     */
    public String ensureThumbnail(String sourceCkfileOid) {
        if (sourceCkfileOid == null || sourceCkfileOid.isBlank()) {
            return null;
        }
        // 命中缓存是最常见的路径（列表每次查询都会走到这里）：先查一张小表，不再碰源文件
        String cached = findCachedThumbnail(sourceCkfileOid);
        if (cached != null) {
            return cached;
        }
        CKFile source = ckFileService.findByOid(sourceCkfileOid);
        if (source == null) {
            return null;
        }
        String mime = source.getMimeType() == null ? "" : source.getMimeType().toLowerCase();
        if (mime.startsWith("image/")) {
            // 已经是浏览器能显示的图片，缩略图就是它自己（也记进缓存，省掉后续的 ck_file 查询）
            remember(sourceCkfileOid, sourceCkfileOid, source.getTenantOid());
            return sourceCkfileOid;
        }
        if (!MIME_PDF.equals(mime)) {
            return null;
        }

        Object lock = renderLocks.computeIfAbsent(sourceCkfileOid, k -> new Object());
        synchronized (lock) {
            try {
                // 双检：等锁期间可能已被其它请求渲染完成
                String again = findCachedThumbnail(sourceCkfileOid);
                if (again != null) {
                    return again;
                }
                return renderAndStore(source);
            } finally {
                renderLocks.remove(sourceCkfileOid, lock);
            }
        }
    }

    // ==================== 内部实现 ====================

    private String findCachedThumbnail(String sourceCkfileOid) {
        try {
            List<String> rows = jdbcTemplate.queryForList(
                    "SELECT thumbnail_ckfile_oid FROM ck_file_thumbnail WHERE source_ckfile_oid = ?",
                    String.class, sourceCkfileOid);
            return rows.isEmpty() ? null : rows.get(0);
        } catch (Exception e) {
            log.warn("读取缩略图缓存失败: sourceCkfileOid={}, error={}", sourceCkfileOid, e.getMessage());
            return null;
        }
    }

    /** 记录「源文件 → 缩略图」映射；已存在时不覆盖（并发下以先写入者为准） */
    private void remember(String sourceCkfileOid, String thumbnailCkfileOid, String tenantOid) {
        remember(sourceCkfileOid, thumbnailCkfileOid, tenantOid, null, null);
    }

    private void remember(String sourceCkfileOid, String thumbnailCkfileOid, String tenantOid,
                          Integer width, Integer height) {
        try {
            jdbcTemplate.update(
                    "INSERT INTO ck_file_thumbnail(source_ckfile_oid, thumbnail_ckfile_oid, width, height, tenant_oid) "
                            + "VALUES (?, ?, ?, ?, ?) ON CONFLICT (source_ckfile_oid) DO NOTHING",
                    sourceCkfileOid, thumbnailCkfileOid, width, height, tenantOid);
        } catch (Exception e) {
            log.warn("记录缩略图映射失败: sourceCkfileOid={}, error={}", sourceCkfileOid, e.getMessage());
        }
    }

    /** 渲染 PDF 首页并落库；任何失败都只记日志并返回 null */
    private String renderAndStore(CKFile source) {
        Path pdfPath = fileStorage.resolvePath(source.getStoragePath(), source.getTenantOid());
        if (pdfPath == null || !Files.exists(pdfPath)) {
            log.warn("缩略图源文件不存在: ckfileOid={}, path={}", source.getOid(), source.getStoragePath());
            return null;
        }
        byte[] png;
        int width;
        int height;
        try (PDDocument doc = PDDocument.load(pdfPath.toFile())) {
            if (doc.getNumberOfPages() == 0) {
                return null;
            }
            BufferedImage image = renderFirstPage(doc);
            if (image == null) {
                return null;
            }
            width = image.getWidth();
            height = image.getHeight();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, "png", out);
            png = out.toByteArray();
        } catch (Exception e) {
            log.warn("PDF 首页渲染失败，列表退回占位图: ckfileOid={}, error={}", source.getOid(), e.getMessage());
            return null;
        }

        try {
            FileStorageService.StoredFile stored = fileStorage.store(
                    new ByteArrayInputStream(png),
                    "thumbnail-" + source.getOid() + ".png",
                    FileStorageService.FileCategory.FILES,
                    source.getTenantOid());

            CKFile thumb = new CKFile();
            thumb.setSourceType(CKFile.SOURCE_LOCAL);
            thumb.setFileName("thumbnail-" + source.getOid() + ".png");
            thumb.setFileSize((long) png.length);
            thumb.setStoragePath(stored.getStoragePath());
            thumb.setMimeType(MIME_PNG);
            thumb.setTenantOid(source.getTenantOid());
            thumb.setCreator("system");
            ckFileService.create(thumb);

            remember(source.getOid(), thumb.getOid(), source.getTenantOid(), width, height);
            // 并发下可能别的请求先写入，以库里的为准
            String winner = findCachedThumbnail(source.getOid());
            return winner != null ? winner : thumb.getOid();
        } catch (Exception e) {
            log.warn("缩略图落库失败: sourceCkfileOid={}, error={}", source.getOid(), e.getMessage());
            return null;
        }
    }

    /** 首页按最长边 {@link #MAX_EDGE} 等比渲染，白底压平（PNG 透明底在列表里会发灰） */
    private BufferedImage renderFirstPage(PDDocument doc) throws IOException {
        PDPage page = doc.getPage(0);
        float pageWidth = page.getCropBox().getWidth();
        float pageHeight = page.getCropBox().getHeight();
        float maxPt = Math.max(pageWidth, pageHeight);
        if (maxPt <= 0) {
            return null;
        }
        float scale = Math.max(MIN_SCALE, Math.min(1f, MAX_EDGE / maxPt));
        BufferedImage rendered = new PDFRenderer(doc).renderImage(0, scale);
        BufferedImage flattened = new BufferedImage(
                rendered.getWidth(), rendered.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = flattened.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, flattened.getWidth(), flattened.getHeight());
            g.drawImage(rendered, 0, 0, null);
        } finally {
            g.dispose();
        }
        return flattened;
    }
}
