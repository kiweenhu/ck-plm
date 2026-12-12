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
 * ECAD 原理图浏览页（{@code ck_ecad_visualization_page}）—— 一份 DSN 的一页 HTML。
 *
 * <p>{@code sheet_index} 与 DSN 页序一致（1 开始），用于前端页签/目录排序；
 * {@code ckfile_oid} 指向该页的自包含 HTML（内联 SVG），可直接走
 * {@code /api/ckfiles/{oid}/stream} 内联浏览。
 */
public class EcadVisualizationPage extends BaseEntity implements TenantEntity {

    /** 所属浏览记录（{@code ck_ecad_visualization.oid}） */
    private String visualizationOid;

    /** 页序（1..N） */
    private Integer sheetIndex;

    /** 页名（优先取 Capture 页名，取不到时用 Sheet-01） */
    private String sheetName;

    /** 该页 HTML 的 ck_file oid */
    private String ckfileOid;

    /** 文件名（如 sheet-001.html） */
    private String fileName;

    /** 文件字节数 */
    private Long fileSize;

    /** 租户 oid */
    private String tenantOid;

    public String getVisualizationOid() {
        return visualizationOid;
    }

    public void setVisualizationOid(String visualizationOid) {
        this.visualizationOid = visualizationOid;
    }

    public Integer getSheetIndex() {
        return sheetIndex;
    }

    public void setSheetIndex(Integer sheetIndex) {
        this.sheetIndex = sheetIndex;
    }

    public String getSheetName() {
        return sheetName;
    }

    public void setSheetName(String sheetName) {
        this.sheetName = sheetName;
    }

    public String getCkfileOid() {
        return ckfileOid;
    }

    public void setCkfileOid(String ckfileOid) {
        this.ckfileOid = ckfileOid;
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

    @Override
    public String getTenantOid() {
        return tenantOid;
    }

    @Override
    public void setTenantOid(String tenantOid) {
        this.tenantOid = tenantOid;
    }
}
