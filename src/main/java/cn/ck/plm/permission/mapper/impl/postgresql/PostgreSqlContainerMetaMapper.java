/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.mapper.impl.postgresql;

import cn.ck.plm.permission.dto.ContainerNode;
import cn.ck.plm.permission.mapper.ContainerMetaMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.ResultMap;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.util.List;

/**
 * {@link ContainerMetaMapper} 的 PostgreSQL 实现。
 */
@Mapper
@ConditionalOnProperty(name = "plm.database.type", havingValue = "postgresql", matchIfMissing = true)
public interface PostgreSqlContainerMetaMapper extends ContainerMetaMapper {

    String LINE_COLS = "oid, 'PRODUCT_LINE' AS container_type, parent_oid, team_oid, " +
            "COALESCE(inherit_disabled, false) AS inherit_disabled";
    String MODEL_COLS = "oid, 'PRODUCT_MODEL' AS container_type, parent_oid, team_oid, " +
            "COALESCE(inherit_disabled, false) AS inherit_disabled";
    String RESOURCE_COLS = "oid, 'CORP_RESOURCE' AS container_type, parent_oid, team_oid, " +
            "COALESCE(inherit_disabled, false) AS inherit_disabled";

    @Override
    @Select("SELECT " + LINE_COLS +
            " FROM ck_product_line WHERE COALESCE(delete_mark, false) = false ORDER BY code ASC")
    @Results(id = "containerNodeResult", value = {
            @Result(property = "oid",             column = "oid"),
            @Result(property = "containerType",   column = "container_type"),
            @Result(property = "parentOid",       column = "parent_oid"),
            @Result(property = "teamOid",         column = "team_oid"),
            @Result(property = "inheritDisabled", column = "inherit_disabled")
    })
    List<ContainerNode> selectAllProductLines();

    @Override
    @Select("SELECT " + MODEL_COLS +
            " FROM ck_product_model WHERE COALESCE(delete_mark, false) = false ORDER BY code ASC")
    @ResultMap("containerNodeResult")
    List<ContainerNode> selectAllProductModels();

    @Override
    @Select("SELECT " + RESOURCE_COLS +
            " FROM ck_resource_container WHERE tenant_oid = #{tenantOid} AND COALESCE(delete_mark, false) = false" +
            " ORDER BY sort_order ASC, code ASC")
    @ResultMap("containerNodeResult")
    List<ContainerNode> selectAllResourceContainers(@Param("tenantOid") String tenantOid);

    @Override
    @Select("SELECT " + LINE_COLS +
            " FROM ck_product_line WHERE oid = #{oid} AND COALESCE(delete_mark, false) = false LIMIT 1")
    @ResultMap("containerNodeResult")
    ContainerNode selectProductLineByOid(@Param("oid") String oid);

    @Override
    @Select("SELECT " + MODEL_COLS +
            " FROM ck_product_model WHERE oid = #{oid} AND COALESCE(delete_mark, false) = false LIMIT 1")
    @ResultMap("containerNodeResult")
    ContainerNode selectProductModelByOid(@Param("oid") String oid);

    @Override
    @Select("SELECT " + RESOURCE_COLS +
            " FROM ck_resource_container WHERE oid = #{oid} AND tenant_oid = #{tenantOid}" +
            " AND COALESCE(delete_mark, false) = false LIMIT 1")
    @ResultMap("containerNodeResult")
    ContainerNode selectResourceContainerByOid(@Param("oid") String oid,
                                               @Param("tenantOid") String tenantOid);
}
