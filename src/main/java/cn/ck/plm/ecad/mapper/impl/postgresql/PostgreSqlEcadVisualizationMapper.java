/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu
 */

package cn.ck.plm.ecad.mapper.impl.postgresql;

import cn.ck.plm.ecad.entity.EcadVisualization;
import cn.ck.plm.ecad.entity.EcadVisualizationPage;
import cn.ck.plm.ecad.mapper.EcadVisualizationMapper;
import org.apache.ibatis.annotations.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.util.List;

/**
 * {@link EcadVisualizationMapper} 的 PostgreSQL 实现（MyBatis 注解模式）。
 */
@Mapper
@ConditionalOnProperty(name = "plm.database.type", havingValue = "postgresql", matchIfMissing = true)
public interface PostgreSqlEcadVisualizationMapper extends EcadVisualizationMapper {

    @Override
    @Insert("INSERT INTO ck_ecad_visualization (oid, tenant_oid, schematic_oid, iteration_oid, " +
            "source_sha1, status, entry_ckfile_oid, sheet_count, generator_version, error_message, " +
            "creator, created_at, updater, updated_at) " +
            "VALUES (#{oid}, #{tenantOid}, #{schematicOid}, #{iterationOid}, " +
            "#{sourceSha1}, #{status}, #{entryCkfileOid}, #{sheetCount}, #{generatorVersion}, #{errorMessage}, " +
            "#{creator}, #{createdAt}, #{updater}, #{updatedAt})")
    int insert(EcadVisualization visualization);

    String SELECT_COLUMNS = "SELECT oid, tenant_oid, schematic_oid, iteration_oid, " +
            "source_sha1, status, entry_ckfile_oid, sheet_count, generator_version, error_message, " +
            "creator, created_at, updater, updated_at FROM ck_ecad_visualization ";

    @Override
    @Select(SELECT_COLUMNS + "WHERE oid = #{oid}")
    @Results(id = "ecadVisualizationResult", value = {
            @Result(property = "oid",              column = "oid"),
            @Result(property = "tenantOid",        column = "tenant_oid"),
            @Result(property = "schematicOid",     column = "schematic_oid"),
            @Result(property = "iterationOid",     column = "iteration_oid"),
            @Result(property = "sourceSha1",       column = "source_sha1"),
            @Result(property = "status",           column = "status"),
            @Result(property = "entryCkfileOid",   column = "entry_ckfile_oid"),
            @Result(property = "sheetCount",       column = "sheet_count"),
            @Result(property = "generatorVersion", column = "generator_version"),
            @Result(property = "errorMessage",     column = "error_message"),
            @Result(property = "creator",          column = "creator"),
            @Result(property = "createdAt",        column = "created_at"),
            @Result(property = "updater",          column = "updater"),
            @Result(property = "updatedAt",        column = "updated_at")
    })
    EcadVisualization selectByOid(@Param("oid") String oid);

    @Override
    @Select(SELECT_COLUMNS + "WHERE iteration_oid = #{iterationOid}")
    @ResultMap("ecadVisualizationResult")
    EcadVisualization selectByIterationOid(@Param("iterationOid") String iterationOid);

    @Override
    @Select(SELECT_COLUMNS + "WHERE schematic_oid = #{schematicOid} " +
            "ORDER BY created_at DESC LIMIT 1")
    @ResultMap("ecadVisualizationResult")
    EcadVisualization selectLatestBySchematic(@Param("schematicOid") String schematicOid);

    @Override
    @Delete("DELETE FROM ck_ecad_visualization_page WHERE visualization_oid IN " +
            "(SELECT oid FROM ck_ecad_visualization WHERE iteration_oid = #{iterationOid})")
    int deletePagesByIteration(@Param("iterationOid") String iterationOid);

    @Override
    @Delete("DELETE FROM ck_ecad_visualization WHERE iteration_oid = #{iterationOid}")
    int deleteByIterationOid(@Param("iterationOid") String iterationOid);

    @Override
    @Insert("INSERT INTO ck_ecad_visualization_page (oid, visualization_oid, sheet_index, sheet_name, " +
            "ckfile_oid, file_name, file_size, tenant_oid, created_at) " +
            "VALUES (#{oid}, #{visualizationOid}, #{sheetIndex}, #{sheetName}, " +
            "#{ckfileOid}, #{fileName}, #{fileSize}, #{tenantOid}, #{createdAt})")
    int insertPage(EcadVisualizationPage page);

    @Override
    @Select("SELECT oid, visualization_oid, sheet_index, sheet_name, ckfile_oid, file_name, " +
            "file_size, tenant_oid, created_at FROM ck_ecad_visualization_page " +
            "WHERE visualization_oid = #{visualizationOid} ORDER BY sheet_index ASC")
    @Results(id = "ecadVisualizationPageResult", value = {
            @Result(property = "oid",             column = "oid"),
            @Result(property = "visualizationOid", column = "visualization_oid"),
            @Result(property = "sheetIndex",      column = "sheet_index"),
            @Result(property = "sheetName",       column = "sheet_name"),
            @Result(property = "ckfileOid",       column = "ckfile_oid"),
            @Result(property = "fileName",        column = "file_name"),
            @Result(property = "fileSize",        column = "file_size"),
            @Result(property = "tenantOid",       column = "tenant_oid"),
            @Result(property = "createdAt",       column = "created_at")
    })
    List<EcadVisualizationPage> selectPages(@Param("visualizationOid") String visualizationOid);

    @Override
    @Delete("DELETE FROM ck_ecad_visualization_page WHERE visualization_oid = #{visualizationOid}")
    int deletePages(@Param("visualizationOid") String visualizationOid);
}
