/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.mapper.impl.postgresql;

import cn.ck.plm.permission.entity.ContainerGrant;
import cn.ck.plm.permission.mapper.ContainerGrantMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.ResultMap;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.util.List;

/**
 * {@link ContainerGrantMapper} 的 PostgreSQL 实现。
 */
@Mapper
@ConditionalOnProperty(name = "plm.database.type", havingValue = "postgresql", matchIfMissing = true)
public interface PostgreSqlContainerGrantMapper extends ContainerGrantMapper {

    String COLS = "oid, container_oid, container_type, role_code, object_type_code, profile, tenant_oid, creator, created_at";
    String TABLE = "ck_container_grant";

    @Override
    @Insert("INSERT INTO " + TABLE + " (" + COLS + ") VALUES (#{oid}, #{containerOid}, #{containerType}, " +
            "#{roleCode}, #{objectTypeCode}, #{profile}, #{tenantOid}, #{creator}, #{createdAt})")
    int insert(ContainerGrant grant);

    @Override
    @Select("SELECT " + COLS + " FROM " + TABLE +
            " WHERE tenant_oid = #{tenantOid} AND container_oid = #{containerOid} " +
            "ORDER BY created_at ASC, oid ASC")
    @Results(id = "containerGrantResult", value = {
            @Result(property = "oid",           column = "oid"),
            @Result(property = "containerOid",  column = "container_oid"),
            @Result(property = "containerType", column = "container_type"),
            @Result(property = "roleCode",      column = "role_code"),
            @Result(property = "objectTypeCode",column = "object_type_code"),
            @Result(property = "profile",       column = "profile"),
            @Result(property = "tenantOid",     column = "tenant_oid"),
            @Result(property = "creator",       column = "creator"),
            @Result(property = "createdAt",     column = "created_at")
    })
    List<ContainerGrant> selectByContainer(@Param("tenantOid") String tenantOid,
                                           @Param("containerOid") String containerOid);

    @Override
    @Select("SELECT " + COLS + " FROM " + TABLE +
            " WHERE tenant_oid = #{tenantOid} " +
            "ORDER BY container_oid ASC, role_code ASC")
    @ResultMap("containerGrantResult")
    List<ContainerGrant> selectAll(@Param("tenantOid") String tenantOid);

    @Override
    @Select("SELECT " + COLS + " FROM " + TABLE +
            " WHERE tenant_oid = #{tenantOid} AND oid = #{oid} LIMIT 1")
    @ResultMap("containerGrantResult")
    ContainerGrant selectByOid(@Param("tenantOid") String tenantOid,
                               @Param("oid") String oid);

    @Override
    @Select("SELECT " + COLS + " FROM " + TABLE +
            " WHERE tenant_oid = #{tenantOid} AND container_oid = #{containerOid} " +
            "AND role_code = #{roleCode} AND object_type_code = #{objectTypeCode} LIMIT 1")
    @ResultMap("containerGrantResult")
    ContainerGrant selectByUnique(@Param("tenantOid") String tenantOid,
                                  @Param("containerOid") String containerOid,
                                  @Param("roleCode") String roleCode,
                                  @Param("objectTypeCode") String objectTypeCode);

    @Override
    @Delete("DELETE FROM " + TABLE + " WHERE tenant_oid = #{tenantOid} AND oid = #{oid}")
    int deleteByOid(@Param("tenantOid") String tenantOid, @Param("oid") String oid);
}
