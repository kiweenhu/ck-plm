/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.mapper.impl.postgresql;

import cn.ck.plm.permission.dto.ObjectContainerRef;
import cn.ck.plm.permission.mapper.PermissionTargetMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.ResultMap;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/**
 * {@link PermissionTargetMapper} 的 PostgreSQL 实现。
 */
@Mapper
@ConditionalOnProperty(name = "plm.database.type", havingValue = "postgresql", matchIfMissing = true)
public interface PostgreSqlPermissionTargetMapper extends PermissionTargetMapper {

    @Override
    @Select("SELECT container_oid, container_type, type_definition_code AS object_type_code " +
            "FROM ck_part WHERE oid = #{oid} LIMIT 1")
    @Results(id = "objectContainerRefResult", value = {
            @Result(property = "containerOid",   column = "container_oid"),
            @Result(property = "containerType",  column = "container_type"),
            @Result(property = "objectTypeCode", column = "object_type_code")
    })
    ObjectContainerRef selectPartContainer(@Param("oid") String oid);

    @Override
    @Select("SELECT container_oid, container_type, type_definition_code AS object_type_code " +
            "FROM ck_document WHERE oid = #{oid} LIMIT 1")
    @ResultMap("objectContainerRefResult")
    ObjectContainerRef selectDocumentContainer(@Param("oid") String oid);

    @Override
    @Select("SELECT container_oid, container_type, type_definition_code AS object_type_code " +
            "FROM ck_eng_document WHERE oid = #{oid} LIMIT 1")
    @ResultMap("objectContainerRefResult")
    ObjectContainerRef selectEngDocumentContainer(@Param("oid") String oid);

    @Override
    @Select("SELECT ed.container_oid AS container_oid, ed.container_type AS container_type, " +
            "ed.type_definition_code AS object_type_code " +
            "FROM ck_ecad_schematic s JOIN ck_eng_document ed ON ed.oid = s.eng_document_oid " +
            "WHERE s.oid = #{oid} LIMIT 1")
    @ResultMap("objectContainerRefResult")
    ObjectContainerRef selectEcadSchematicContainer(@Param("oid") String oid);

    @Override
    @Select("SELECT master_oid FROM ck_eng_document_iteration WHERE oid = #{oid} LIMIT 1")
    String selectEngDocOidByIterationOid(@Param("oid") String iterationOid);

    @Override
    @Select("SELECT ei.master_oid FROM ck_cad_visualization cv " +
            "JOIN ck_eng_document_iteration ei ON ei.oid = cv.eng_doc_iteration_oid " +
            "WHERE cv.oid = #{oid} LIMIT 1")
    String selectEngDocOidByVisualizationOid(@Param("oid") String visualizationOid);

    @Override
    @Select("SELECT eng_document_oid FROM ck_ecad_schematic WHERE oid = #{oid} LIMIT 1")
    String selectEngDocOidBySchematicOid(@Param("oid") String schematicOid);

    @Override
    @Select("SELECT master_oid FROM ck_eng_document_iteration " +
            "WHERE ckfile_oid = #{oid} OR step_ckfile_oid = #{oid} LIMIT 1")
    String selectEngDocOidByCkfileOid(@Param("oid") String ckfileOid);

    @Override
    @Select("SELECT master_oid FROM ck_document_iteration WHERE ckfile_oid = #{oid} LIMIT 1")
    String selectDocumentOidByCkfileOid(@Param("oid") String ckfileOid);

    @Override
    @Select("SELECT master_oid FROM ck_part_iteration WHERE oid = #{oid} LIMIT 1")
    String selectPartOidByIterationOid(@Param("oid") String iterationOid);

    @Override
    @Select("SELECT master_oid FROM ck_part_iteration WHERE oid = " +
            "(SELECT parent_iteration_oid FROM ck_bom_links WHERE oid = #{oid}) LIMIT 1")
    String selectPartOidByBomLinkOid(@Param("oid") String bomLinkOid);

    @Override
    @Select("SELECT pi.master_oid FROM ck_bom_substitute_link s " +
            "JOIN ck_bom_links bl ON bl.oid = s.bom_link_oid " +
            "JOIN ck_part_iteration pi ON pi.oid = bl.parent_iteration_oid " +
            "WHERE s.oid = #{oid} LIMIT 1")
    String selectPartOidByBomSubstituteOid(@Param("oid") String substituteOid);

    @Override
    @Select("SELECT master_oid FROM ck_part_iteration WHERE oid = " +
            "(SELECT parent_iteration_oid FROM ck_bom_substitute_group WHERE oid = #{oid}) LIMIT 1")
    String selectPartOidByBomSubstituteGroupOid(@Param("oid") String groupOid);

    @Override
    @Select("SELECT COALESCE(s.part_oid, pi.master_oid) FROM ck_bom_snapshot s " +
            "LEFT JOIN ck_part_iteration pi ON pi.oid = s.iteration_oid " +
            "WHERE s.oid = #{oid} LIMIT 1")
    String selectPartOidByBomSnapshotOid(@Param("oid") String snapshotOid);

    @Override
    @Select("SELECT pi.master_oid FROM ck_doc_part_link l " +
            "JOIN ck_part_iteration pi ON pi.oid = l.part_iteration_oid " +
            "WHERE l.oid = #{oid} LIMIT 1")
    String selectPartOidByDocPartLinkOid(@Param("oid") String linkOid);

    @Override
    @Select("SELECT pi.master_oid FROM ck_eng_doc_part_link l " +
            "JOIN ck_part_iteration pi ON pi.oid = l.part_iteration_oid " +
            "WHERE l.oid = #{oid} LIMIT 1")
    String selectPartOidByEngDocPartLinkOid(@Param("oid") String linkOid);

    @Override
    @Select("SELECT part_oid FROM ck_part_aml WHERE oid = #{oid} LIMIT 1")
    String selectPartOidByAmlOid(@Param("oid") String amlOid);

    @Override
    @Select("SELECT a.part_oid FROM ck_part_avl v " +
            "JOIN ck_part_aml a ON a.oid = v.aml_oid WHERE v.oid = #{oid} LIMIT 1")
    String selectPartOidByAvlOid(@Param("oid") String avlOid);

    @Override
    @Select("SELECT role_a_part_oid FROM ck_part_alternate_link WHERE oid = #{oid} LIMIT 1")
    String selectPartOidByAlternateLinkOid(@Param("oid") String linkOid);
}
