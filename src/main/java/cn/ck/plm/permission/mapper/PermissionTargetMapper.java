/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.mapper;

import cn.ck.plm.permission.dto.ObjectContainerRef;
import org.apache.ibatis.annotations.Param;

/**
 * 业务对象 → 所属容器 的轻量查询（权限判定用）。
 *
 * <p>只查 {@code container_oid / container_type}，不经过各宿主 Service（避免循环依赖与多余 I/O）。
 * 依赖租户拦截器注入当前租户条件（业务表默认行为）。
 */
public interface PermissionTargetMapper {

    ObjectContainerRef selectPartContainer(@Param("oid") String oid);

    ObjectContainerRef selectDocumentContainer(@Param("oid") String oid);

    ObjectContainerRef selectEngDocumentContainer(@Param("oid") String oid);

    /** ECAD 原理图对象：通过 eng_document_oid 关联到工程数据取容器 */
    ObjectContainerRef selectEcadSchematicContainer(@Param("oid") String oid);

    // ==================== 工程数据附属对象 → 工程数据主对象 oid / 所属容器 ====================

    /** 工程数据迭代 → 工程数据主对象 */
    String selectEngDocOidByIterationOid(@Param("oid") String iterationOid);

    /** CAD 轻量化记录 → 工程数据迭代 → 工程数据主对象 */
    String selectEngDocOidByVisualizationOid(@Param("oid") String visualizationOid);

    /** ECAD 原理图 → 工程数据主对象 */
    String selectEngDocOidBySchematicOid(@Param("oid") String schematicOid);

    /** 文件 oid → 工程数据迭代所属主对象 */
    String selectEngDocOidByCkfileOid(@Param("oid") String ckfileOid);

    /** 文件 oid → 通用文档迭代所属主对象 */
    String selectDocumentOidByCkfileOid(@Param("oid") String ckfileOid);

    // ==================== 零件附属对象 → 所属零件主对象 oid ====================

    /** 零件迭代 → 零件主对象 */
    String selectPartOidByIterationOid(@Param("oid") String iterationOid);

    /** BOM 行 → 父件迭代所属零件主对象 */
    String selectPartOidByBomLinkOid(@Param("oid") String bomLinkOid);

    /** 局部替代行 → 所属 BOM 行父件迭代的零件主对象 */
    String selectPartOidByBomSubstituteOid(@Param("oid") String substituteOid);

    /** 成组替代组 → 父件迭代所属零件主对象 */
    String selectPartOidByBomSubstituteGroupOid(@Param("oid") String groupOid);

    /** BOM 快照 → 零件主对象 */
    String selectPartOidByBomSnapshotOid(@Param("oid") String snapshotOid);

    /** 零件-文档关联 → 零件迭代所属零件主对象 */
    String selectPartOidByDocPartLinkOid(@Param("oid") String linkOid);

    /** 工程数据-零件关联 → 零件迭代所属零件主对象 */
    String selectPartOidByEngDocPartLinkOid(@Param("oid") String linkOid);

    /** AML 行 → 零件主对象 */
    String selectPartOidByAmlOid(@Param("oid") String amlOid);

    /** AVL 行 → 所属 AML 行 → 零件主对象 */
    String selectPartOidByAvlOid(@Param("oid") String avlOid);

    /** 双向替代关系 → roleA 零件主对象 */
    String selectPartOidByAlternateLinkOid(@Param("oid") String linkOid);
}
