/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.document.mapper;

import cn.ck.plm.document.entity.EngineeringDocument;

import java.util.List;

/**
 * 工程数据主数据（{@code ck_eng_document}）数据访问接口。
 *
 * <p>参照 Windchill {@code wt.epm.EPMDocumentMaster}，与 {@link DocumentMapper}（通用文档）并列。
 * 实现见 {@code impl/postgresql/PostgreSqlEngineeringDocumentMapper}。
 */
public interface EngineeringDocumentMapper {

    /** 新增工程数据主对象 */
    int insert(EngineeringDocument engDocument);

    /** 更新工程数据主对象基本的容器/文件夹/阶段/分类信息 */
    int update(EngineeringDocument engDocument);

    /** 按 oid 删除（物理删除，子版本由调用方负责） */
    int deleteByOid(String oid);

    /** 按 oid 查询 */
    EngineeringDocument selectByOid(String oid);

    /** 按所属容器查询 */
    List<EngineeringDocument> selectByContainerOid(String containerOid);

    /** 按所属容器 + 阶段查询 */
    List<EngineeringDocument> selectByContainerAndStage(String containerOid, String stageOid);

    /** 按文件夹查询 */
    List<EngineeringDocument> selectByFolderOid(String folderOid);

    /** 按类型定义编码查询（如 FOOTPRINT / SYMBOL / DRAWING_2D） */
    List<EngineeringDocument> selectByTypeDefinitionCode(String typeDefinitionCode);

    /** 统计引用指定分类的主对象数量（分类删除前校验用） */
    int countByClassificationOid(String classificationOid);

    /**
     * 按数模文件名或工程数据 name 反查归属容器（用于 CAD 检入自动识别归属系列/型号）。
     * 匹配范围限定在同一租户内、不限制容器：工程数据没有租户内 name 唯一索引，
     * 已存在于其它系列/型号的数模必须能被识别为「引用」，不能因为当前选了别的系列就判成新增。
     * tenantOid 必须显式传入：SQL 里的 OR 分支不能被通用的租户拦截器追加到末尾后漏过滤。
     */
    java.util.List<java.util.Map<String, Object>> selectContainerByFileName(
            @org.apache.ibatis.annotations.Param("fileName") String fileName,
            @org.apache.ibatis.annotations.Param("tenantOid") String tenantOid);

    /** 批量按数模文件名反查（检入时一次查询所有未命中模型，消除 N+1） */
    java.util.List<java.util.Map<String, Object>> selectContainersByFileNames(
            @org.apache.ibatis.annotations.Param("fileNames") java.util.List<String> fileNames,
            @org.apache.ibatis.annotations.Param("tenantOid") String tenantOid);
}
