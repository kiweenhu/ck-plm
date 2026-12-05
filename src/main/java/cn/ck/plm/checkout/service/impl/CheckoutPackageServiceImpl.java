/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.checkout.service.impl;

import cn.ck.plm.base.entity.CKFile;
import cn.ck.plm.base.mapper.CKFileMapper;
import cn.ck.plm.base.service.FileStorageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 按插件传来的「更新清单」打包数模源文件，供 Creo 插件增量下载。
 *
 * <p>包结构：
 * <pre>
 *   manifest.json   { "files": [ { "oid": "...", "fileName": "...", "digest": "..." } ] }
 *   files/&lt;oid&gt;     原始字节（与 manifest 一一对应）
 * </pre>
 * 条目名用 oid 而非文件名，彻底避开同名文件覆盖；插件按 manifest 里的 fileName 落盘。
 *
 * <p>统一用 STORE（不压缩）：Creo 数模本身已压缩，且插件端是无 zlib 依赖的极简 zip 解析器，
 * 只支持 STORE。manifest 本身也是 STORE。
 *
 * <p>打包过程全程流式：不在堆里保存整份文件，也不保存整份 zip；大文件仅占用固定大小的缓冲区。
 * STORE 条目要求在写数据前就把 CRC 和长度写进 local header，因此在准备阶段先流式扫一遍文件算 CRC，
 * 真正传输时再流式读一遍。相比原来「整份读入 byte[] + 整包 ByteArrayOutputStream + toByteArray() 再复制」，
 * 内存占用从 O(文件大小总和) 降为 O(缓冲区大小)。
 */
@Service
public class CheckoutPackageServiceImpl {

    private static final Logger log = LoggerFactory.getLogger(CheckoutPackageServiceImpl.class);

    private static final int BUFFER_SIZE = 64 * 1024;

    /** ZIP64 门槛：超过该值 ZipOutputStream 会写额外字段，Content-Length 不再能简单算出 */
    private static final long ZIP64_MAGIC = 0xFFFFFFFFL;

    private final CKFileMapper ckFileMapper;
    private final FileStorageService fileStorage;
    private final ObjectMapper objectMapper;

    public CheckoutPackageServiceImpl(CKFileMapper ckFileMapper,
                                      FileStorageService fileStorage,
                                      ObjectMapper objectMapper) {
        this.ckFileMapper = ckFileMapper;
        this.fileStorage = fileStorage;
        this.objectMapper = objectMapper;
    }

    /**
     * 准备打包所需的数据（查库、校验文件、算 CRC/size、生成 manifest），不做大块内容读取。
     *
     * @return null 表示清单为空或无可用文件
     */
    public PackagePlan preparePackage(List<String> oids) {
        if (oids == null || oids.isEmpty()) return null;

        List<String> normalized = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String oid : oids) {
            if (oid == null || oid.isBlank()) continue;
            String trimmed = oid.trim();
            if (seen.add(trimmed)) normalized.add(trimmed);
        }
        if (normalized.isEmpty()) return null;

        // 一次 IN 查询替代逐条 selectByOid，清单较长时避免 N+1 往返
        Map<String, CKFile> byOid = new HashMap<>();
        try {
            for (CKFile file : ckFileMapper.selectByOids(normalized)) {
                if (file != null && file.getOid() != null) {
                    byOid.put(file.getOid(), file);
                }
            }
        } catch (Exception e) {
            log.warn("批量查询 ckfile 失败，回退逐条查询: {}", e.getMessage());
            for (String oid : normalized) {
                byOid.put(oid, ckFileMapper.selectByOid(oid));
            }
        }

        List<ZipSource> sources = new ArrayList<>();
        List<Map<String, Object>> manifestFiles = new ArrayList<>();
        for (String oid : normalized) {
            CKFile file = byOid.get(oid);
            if (file == null) {
                log.warn("更新清单中的 ckfile 不存在: {}", oid);
                continue;
            }
            Path path;
            try {
                path = fileStorage.resolvePath(file.getStoragePath(), file.getTenantOid());
            } catch (Exception e) {
                log.warn("解析 ckfile 路径失败: {} - {}", oid, e.getMessage());
                continue;
            }
            if (path == null || !Files.isRegularFile(path)) {
                log.warn("更新清单中的 ckfile 文件缺失: {} path={}", oid, path);
                continue;
            }

            long size;
            long crc;
            try {
                size = Files.size(path);
                crc = crc32(path);
            } catch (IOException e) {
                log.warn("更新清单中的 ckfile 无法读取: {} path={} - {}", oid, path, e.getMessage());
                continue;
            }
            sources.add(new ZipSource("files/" + oid, path, size, crc));

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("oid", file.getOid());
            m.put("fileName", file.getFileName() == null || file.getFileName().isBlank()
                    ? file.getOid() : file.getFileName());
            m.put("digest", file.getDigest());
            manifestFiles.add(m);
        }
        if (sources.isEmpty()) return null;

        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("files", manifestFiles);
        byte[] manifestBytes;
        try {
            manifestBytes = objectMapper.writeValueAsBytes(manifest);
        } catch (IOException e) {
            throw new IllegalStateException("生成 manifest 失败: " + e.getMessage(), e);
        }
        // 插件端约定 manifest.json 是第一个条目
        sources.add(0, new ZipSource("manifest.json", manifestBytes));

        return new PackagePlan(sources);
    }

    /**
     * 将准备好的包流式写入输出流。由调用方决定是否关闭输出流。
     */
    public void writePackage(PackagePlan plan, OutputStream out) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(out, BUFFER_SIZE),
                StandardCharsets.UTF_8)) {
            for (ZipSource source : plan.sources) {
                ZipEntry entry = new ZipEntry(source.name);
                entry.setMethod(ZipEntry.STORED);
                entry.setSize(source.size);
                entry.setCompressedSize(source.size);
                entry.setCrc(source.crc);
                zip.putNextEntry(entry);

                if (source.inline != null) {
                    zip.write(source.inline);
                } else {
                    try (InputStream in = Files.newInputStream(source.path)) {
                        byte[] buffer = new byte[BUFFER_SIZE];
                        int n;
                        while ((n = in.read(buffer)) != -1) {
                            zip.write(buffer, 0, n);
                        }
                    }
                }
                zip.closeEntry();
            }
        }
    }

    /** 流式计算 CRC32，不把文件内容读进内存 */
    private static long crc32(Path path) throws IOException {
        CRC32 crc = new CRC32();
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buffer = new byte[BUFFER_SIZE];
            int n;
            while ((n = in.read(buffer)) != -1) {
                crc.update(buffer, 0, n);
            }
        }
        return crc.getValue();
    }

    /** 一个待写入 zip 的条目：要么来自磁盘文件，要么来自内存中的小段字节（manifest） */
    private static final class ZipSource {
        final String name;
        final Path path;
        final byte[] inline;
        final long size;
        final long crc;

        ZipSource(String name, byte[] inline) {
            this.name = name;
            this.path = null;
            this.inline = inline;
            this.size = inline.length;
            CRC32 crc32 = new CRC32();
            crc32.update(inline);
            this.crc = crc32.getValue();
        }

        ZipSource(String name, Path path, long size, long crc) {
            this.name = name;
            this.path = path;
            this.inline = null;
            this.size = size;
            this.crc = crc;
        }
    }

    /** 打包计划：条目清单 + 可预测的响应 Content-Length（ZIP64 场景为 -1） */
    public static final class PackagePlan {
        private final List<ZipSource> sources;
        private final long totalSize;

        PackagePlan(List<ZipSource> sources) {
            this.sources = sources;
            long total = 22; // EOCD
            boolean zip64 = false;
            for (ZipSource source : sources) {
                int nameLength = source.name.getBytes(StandardCharsets.UTF_8).length;
                if (source.size >= ZIP64_MAGIC || nameLength > 0xFFFF) {
                    zip64 = true;
                    break;
                }
                // local header + name + data + central directory + name
                total += 30L + nameLength + source.size + 46L + nameLength;
            }
            this.totalSize = zip64 || total >= ZIP64_MAGIC ? -1 : total;
        }

        public long getTotalSize() {
            return totalSize;
        }
    }
}
