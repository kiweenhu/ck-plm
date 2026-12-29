/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.resource.mapper.impl.postgresql;

import cn.ck.plm.resource.entity.ResourceLibraryAdmin;
import cn.ck.plm.resource.mapper.ResourceLibraryAdminMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.util.List;

/**
 * {@link ResourceLibraryAdminMapper} 的 PostgreSQL 实现。
 */
@Mapper
@ConditionalOnProperty(name = "plm.database.type", havingValue = "postgresql", matchIfMissing = true)
public interface PostgreSqlResourceLibraryAdminMapper extends ResourceLibraryAdminMapper {

    String TABLE = "ck_resource_library_admin";
    String COLS = "oid, tenant_oid, container_oid, user_id, creator, created_at";

    @Override
    @Insert("INSERT INTO " + TABLE + " (" + COLS + ") VALUES (#{oid}, #{tenantOid}, #{containerOid}, " +
            "#{userId}, #{creator}, #{createdAt}) ON CONFLICT (tenant_oid, container_oid, user_id) DO NOTHING")
    int insert(ResourceLibraryAdmin admin);

    @Override
    @Delete("DELETE FROM " + TABLE + " WHERE tenant_oid = #{tenantOid} AND container_oid = #{containerOid} " +
            "AND user_id = #{userId}")
    int delete(@Param("tenantOid") String tenantOid,
               @Param("containerOid") String containerOid,
               @Param("userId") String userId);

    @Override
    @Select("SELECT " + COLS + " FROM " + TABLE +
            " WHERE tenant_oid = #{tenantOid} ORDER BY container_oid ASC, created_at ASC, user_id ASC")
    @Results(id = "resourceLibraryAdminResult", value = {
            @Result(property = "oid",          column = "oid"),
            @Result(property = "tenantOid",    column = "tenant_oid"),
            @Result(property = "containerOid", column = "container_oid"),
            @Result(property = "userId",       column = "user_id"),
            @Result(property = "creator",      column = "creator"),
            @Result(property = "createdAt",    column = "created_at")
    })
    List<ResourceLibraryAdmin> selectByTenant(@Param("tenantOid") String tenantOid);

    @Override
    @Select("SELECT container_oid FROM " + TABLE +
            " WHERE tenant_oid = #{tenantOid} AND user_id = #{userId}")
    List<String> selectContainerOidsByUser(@Param("tenantOid") String tenantOid,
                                           @Param("userId") String userId);
}
