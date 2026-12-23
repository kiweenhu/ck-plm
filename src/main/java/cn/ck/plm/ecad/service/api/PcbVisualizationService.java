/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu
 */

package cn.ck.plm.ecad.service.api;

import cn.ck.plm.ecad.entity.PcbVisualization;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * PCB 布局图轻量化产物的存取与查询。
 */
public interface PcbVisualizationService {

    /**
     * 保存一次检入的 PCB 衍生文件：IPC-2581 轻量化 XML 与/或 BRD PDF 预览，
     * 文件各自落一个 CKFile，并登记轻量化记录。
     *
     * @param engDocumentOid PCB_LAYOUT 工程数据主对象 oid
     * @param iterationOid   检入迭代 oid；为空时取该工程数据最新迭代
     * @param file           IPC-2581 XML 文件（可空）
     * @param pdf            BRD PDF 预览文件（可空，可多页）
     * @param user           检入人
     * @return 登记好的轻量化记录
     */
    PcbVisualization storeArtifacts(String engDocumentOid, String iterationOid,
                                    MultipartFile file, MultipartFile pdf, String user) throws IOException;

    /** 按工程数据取最近一份轻量化记录 */
    PcbVisualization getLatestByEngDocument(String engDocumentOid);

    /** 按 oid 取轻量化记录 */
    PcbVisualization getByOid(String oid);
}
