/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.cad.mapper;

import cn.ck.plm.cad.entity.CadIntegrationConfig;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/** CAD 集成配置持久化（表 {@code ck_cad_integration_config}，一租户一行）。 */
@Mapper
@ConditionalOnProperty(name = "plm.database.type", havingValue = "postgresql", matchIfMissing = true)
public interface CadIntegrationConfigMapper {

    String TABLE = "ck_cad_integration_config";

    @Select("SELECT * FROM " + TABLE + " WHERE tenant_oid = #{tenantOid} LIMIT 1")
    CadIntegrationConfig selectByTenant(@Param("tenantOid") String tenantOid);

    @Insert("INSERT INTO " + TABLE + " (oid, auto_build_bom, attribute_mappings, tenant_oid, "
            + "creator, created_at, updater, updated_at) VALUES ("
            + "#{oid}, #{autoBuildBom}, #{attributeMappings}, #{tenantOid}, "
            + "#{creator}, #{createdAt}, #{updater}, #{updatedAt})")
    int insert(CadIntegrationConfig config);

    @Update("UPDATE " + TABLE + " SET auto_build_bom = #{autoBuildBom}, "
            + "attribute_mappings = #{attributeMappings}, updater = #{updater}, updated_at = #{updatedAt} "
            + "WHERE oid = #{oid}")
    int update(CadIntegrationConfig config);
}
