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
 * ECAD 原理图在线浏览记录（{@code ck_ecad_visualization}）—— 一次「检入迭代 → Web 可浏览 HTML」的登记。
 *
 * <h3>为什么单独一张表</h3>
 * 机械/图纸轻量化（{@code ck_cad_visualization}、{@code ck_drawing_visualization}）挂在
 * {@code eng_doc_iteration_oid} 上，产物是固定几列；原理图的迭代在
 * {@code ck_ecad_schematic_iteration}，且一份 DSN 的图页数不固定，
 * 固定列放不下，因此本表只记头部信息，页明细落在
 * {@code ck_ecad_visualization_page}。
 *
 * <h3>产物怎么存</h3>
 * 每页 HTML 是独立的 {@code ck_file} 记录，落在 {@code FileCategory.CAD} 目录，
 * 下载、权限、清理全部走既有通道；前端用 {@code /api/ckfiles/{oid}/stream} 直接内联浏览。
 */
public class EcadVisualization extends BaseEntity implements TenantEntity {

    /** 所属原理图（{@code ck_ecad_schematic.oid}） */
    private String schematicOid;

    /** 所属迭代（{@code ck_ecad_schematic_iteration.oid}），一次迭代只有一份浏览产物 */
    private String iterationOid;

    /** 源 DSN 内容指纹（排查用，不参与去重键） */
    private String sourceSha1;

    /** 生成状态：SUCCESS / FAILED */
    private String status;

    /** 默认打开的页（第一页 HTML 的 ck_file oid） */
    private String entryCkfileOid;

    /** 图页数 */
    private Integer sheetCount;

    /** 生成器版本（如 capture-gs-svg/1） */
    private String generatorVersion;

    /** 失败原因 */
    private String errorMessage;

    /** 租户 oid */
    private String tenantOid;

    public String getSchematicOid() {
        return schematicOid;
    }

    public void setSchematicOid(String schematicOid) {
        this.schematicOid = schematicOid;
    }

    public String getIterationOid() {
        return iterationOid;
    }

    public void setIterationOid(String iterationOid) {
        this.iterationOid = iterationOid;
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

    public String getEntryCkfileOid() {
        return entryCkfileOid;
    }

    public void setEntryCkfileOid(String entryCkfileOid) {
        this.entryCkfileOid = entryCkfileOid;
    }

    public Integer getSheetCount() {
        return sheetCount;
    }

    public void setSheetCount(Integer sheetCount) {
        this.sheetCount = sheetCount;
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
