/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu
 */

package cn.ck.plm.ecad.entity;

import cn.ck.plm.base.entity.BaseEntity;
import cn.ck.plm.base.entity.TenantEntity;

/**
 * PCB 布局图轻量化记录（{@code ck_pcb_visualization}）—— 一次「PCB_LAYOUT 迭代 → IPC-2581 轻量化文件」的登记。
 *
 * <p>为什么不复用 {@code ck_ecad_visualization}：那张表绑定的是原理图
 * （{@code schematic_oid} + {@code ck_ecad_schematic_iteration}）的多页 HTML 浏览产物，
 * 页子表也是按图页组织的；PCB 布局图是 {@code ENG_DOCUMENT} 下的 {@code PCB_LAYOUT}
 * 子类型，轻量化产物是单个 IPC-2581 XML 文件，语义和结构都不同。
 * 本表与 {@code ck_cad_visualization} / {@code ck_drawing_visualization} 同构，
 * 由 {@code eng_document_oid} + {@code iteration_oid} 定位。
 *
 * <p>IPC-2581 文件本身作为独立的 {@code ck_file} 记录落在 {@code FileCategory.CAD}，
 * 复用既有的下载、权限与清理通道；前端通过 {@code /api/ckfiles/{oid}/stream} 读取。
 */
public class PcbVisualization extends BaseEntity implements TenantEntity {

    /** 所属工程数据（{@code ck_eng_document.oid}，软类型 PCB_LAYOUT） */
    private String engDocumentOid;

    /** 所属迭代（{@code ck_eng_document_iteration.oid}），一次迭代只保留一份轻量化文件 */
    private String iterationOid;

    /** 轻量化格式：IPC-2581 */
    private String format;

    /** 轻量化产物 CKFile oid（IPC-2581 XML） */
    private String fileCkfileOid;

    /** BRD PDF 预览/缩略图源文件 CKFile oid（可多页，缩略图取首页渲染） */
    private String pdfCkfileOid;

    /** 轻量化文件名 */
    private String fileName;

    /** 文件字节数 */
    private Long fileSize;

    /** 源文件内容指纹（排查用，可选） */
    private String sourceSha1;

    /** 生成状态：SUCCESS / FAILED */
    private String status;

    /** 生成器版本（如 cadence-ipc2581_out/1） */
    private String generatorVersion;

    /** 失败原因 */
    private String errorMessage;

    /** 租户 oid */
    private String tenantOid;

    public String getEngDocumentOid() {
        return engDocumentOid;
    }

    public void setEngDocumentOid(String engDocumentOid) {
        this.engDocumentOid = engDocumentOid;
    }

    public String getIterationOid() {
        return iterationOid;
    }

    public void setIterationOid(String iterationOid) {
        this.iterationOid = iterationOid;
    }

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public String getFileCkfileOid() {
        return fileCkfileOid;
    }

    public void setFileCkfileOid(String fileCkfileOid) {
        this.fileCkfileOid = fileCkfileOid;
    }

    public String getPdfCkfileOid() {
        return pdfCkfileOid;
    }

    public void setPdfCkfileOid(String pdfCkfileOid) {
        this.pdfCkfileOid = pdfCkfileOid;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public Long getFileSize() {
        return fileSize;
    }

    public void setFileSize(Long fileSize) {
        this.fileSize = fileSize;
    }

    public String getSourceSha1() {
        return sourceSha1;
    }

    public void setSourceSha1(String sourceSha1) {
        this.sourceSha1 = sourceSha1;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getGeneratorVersion() {
        return generatorVersion;
    }

    public void setGeneratorVersion(String generatorVersion) {
        this.generatorVersion = generatorVersion;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    @Override
    public String getTenantOid() {
        return tenantOid;
    }

    @Override
    public void setTenantOid(String tenantOid) {
        this.tenantOid = tenantOid;
    }
}
