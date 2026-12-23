/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu
 */

package cn.ck.plm.ecad.mapper.impl.postgresql;

import cn.ck.plm.ecad.entity.PcbVisualization;
import cn.ck.plm.ecad.mapper.PcbVisualizationMapper;
import org.apache.ibatis.annotations.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/**
 * {@link PcbVisualizationMapper} 的 PostgreSQL 实现（MyBatis 注解模式）。
 */
@Mapper
@ConditionalOnProperty(name = "plm.database.type", havingValue = "postgresql", matchIfMissing = true)
public interface PostgreSqlPcbVisualizationMapper extends PcbVisualizationMapper {

    @Override
    @Insert("INSERT INTO ck_pcb_visualization (oid, tenant_oid, eng_document_oid, iteration_oid, " +
            "format, file_ckfile_oid, pdf_ckfile_oid, file_name, file_size, source_sha1, status, " +
            "generator_version, error_message, creator, created_at, updater, updated_at) " +
            "VALUES (#{oid}, #{tenantOid}, #{engDocumentOid}, #{iterationOid}, " +
            "#{format}, #{fileCkfileOid}, #{pdfCkfileOid}, #{fileName}, #{fileSize}, #{sourceSha1}, #{status}, " +
            "#{generatorVersion}, #{errorMessage}, #{creator}, #{createdAt}, #{updater}, #{updatedAt})")
    int insert(PcbVisualization visualization);

    String SELECT_COLUMNS = "SELECT oid, tenant_oid, eng_document_oid, iteration_oid, " +
            "format, file_ckfile_oid, pdf_ckfile_oid, file_name, file_size, source_sha1, status, " +
            "generator_version, error_message, creator, created_at, updater, updated_at " +
            "FROM ck_pcb_visualization ";

    @Override
    @Select(SELECT_COLUMNS + "WHERE oid = #{oid}")
    @Results(id = "pcbVisualizationResult", value = {
            @Result(property = "oid",              column = "oid"),
            @Result(property = "tenantOid",        column = "tenant_oid"),
            @Result(property = "engDocumentOid",   column = "eng_document_oid"),
            @Result(property = "iterationOid",     column = "iteration_oid"),
            @Result(property = "format",           column = "format"),
            @Result(property = "fileCkfileOid",    column = "file_ckfile_oid"),
            @Result(property = "pdfCkfileOid",     column = "pdf_ckfile_oid"),
            @Result(property = "fileName",         column = "file_name"),
            @Result(property = "fileSize",         column = "file_size"),
            @Result(property = "sourceSha1",       column = "source_sha1"),
            @Result(property = "status",           column = "status"),
            @Result(property = "generatorVersion", column = "generator_version"),
            @Result(property = "errorMessage",     column = "error_message"),
            @Result(property = "creator",          column = "creator"),
            @Result(property = "createdAt",        column = "created_at"),
            @Result(property = "updater",          column = "updater"),
            @Result(property = "updatedAt",        column = "updated_at")
    })
    PcbVisualization selectByOid(@Param("oid") String oid);

    @Override
    @Select(SELECT_COLUMNS + "WHERE iteration_oid = #{iterationOid}")
    @ResultMap("pcbVisualizationResult")
    PcbVisualization selectByIterationOid(@Param("iterationOid") String iterationOid);

    @Override
    @Select(SELECT_COLUMNS + "WHERE eng_document_oid = #{engDocumentOid} " +
            "ORDER BY created_at DESC LIMIT 1")
    @ResultMap("pcbVisualizationResult")
    PcbVisualization selectLatestByEngDocument(@Param("engDocumentOid") String engDocumentOid);

    @Override
    @Delete("DELETE FROM ck_pcb_visualization WHERE iteration_oid = #{iterationOid}")
    int deleteByIterationOid(@Param("iterationOid") String iterationOid);
}
