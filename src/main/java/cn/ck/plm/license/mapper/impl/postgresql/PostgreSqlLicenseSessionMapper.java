/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.license.mapper.impl.postgresql;

import cn.ck.plm.license.entity.LicenseSession;
import cn.ck.plm.license.mapper.LicenseSessionMapper;
import org.apache.ibatis.annotations.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Mapper
@ConditionalOnProperty(name = "plm.database.type", havingValue = "postgresql", matchIfMissing = true)
public interface PostgreSqlLicenseSessionMapper extends LicenseSessionMapper {

    String TABLE = "ck_license_session";
    String COLS = "oid, tenant_oid, session_token, product_code, user_oid, username, client_id, "
            + "status, acquired_at, last_heartbeat_at, expires_at, creator, created_at, updater, updated_at";
    String SELECT = "SELECT " + COLS + " FROM " + TABLE + " ";

    @Override
    @Insert("INSERT INTO " + TABLE + " (" + COLS + ") VALUES ("
            + "#{oid}, #{tenantOid}, #{sessionToken}, #{productCode}, #{userOid}, #{username}, "
            + "#{clientId}, #{status}, #{acquiredAt}, #{lastHeartbeatAt}, #{expiresAt}, "
            + "#{creator}, #{createdAt}, #{updater}, #{updatedAt})")
    int insert(LicenseSession session);

    @Override
    @Update("UPDATE " + TABLE + " SET status = #{status}, last_heartbeat_at = #{lastHeartbeatAt}, "
            + "expires_at = #{expiresAt}, updater = #{updater}, updated_at = #{updatedAt} "
            + "WHERE oid = #{oid}")
    int update(LicenseSession session);

    @Results(id = "licenseSessionResult", value = {
            @Result(property = "oid", column = "oid"),
            @Result(property = "tenantOid", column = "tenant_oid"),
            @Result(property = "sessionToken", column = "session_token"),
            @Result(property = "productCode", column = "product_code"),
            @Result(property = "userOid", column = "user_oid"),
            @Result(property = "username", column = "username"),
            @Result(property = "clientId", column = "client_id"),
            @Result(property = "status", column = "status"),
            @Result(property = "acquiredAt", column = "acquired_at"),
            @Result(property = "lastHeartbeatAt", column = "last_heartbeat_at"),
            @Result(property = "expiresAt", column = "expires_at"),
            @Result(property = "creator", column = "creator"),
            @Result(property = "createdAt", column = "created_at"),
            @Result(property = "updater", column = "updater"),
            @Result(property = "updatedAt", column = "updated_at")
    })
    @Override
    @Select(SELECT + "WHERE session_token = #{sessionToken}")
    LicenseSession selectByToken(@Param("sessionToken") String sessionToken);

    @Override
    @ResultMap("licenseSessionResult")
    @Select(SELECT + "WHERE tenant_oid = #{tenantOid} AND product_code = #{productCode} "
            + "AND status = 'ACTIVE' AND expires_at > #{now} ORDER BY username, acquired_at")
    java.util.List<LicenseSession> selectActiveByProduct(@Param("tenantOid") String tenantOid,
                                                         @Param("productCode") String productCode,
                                                         @Param("now") java.time.LocalDateTime now);

    @Override
    @ResultMap("licenseSessionResult")
    @Select(SELECT + "WHERE tenant_oid = #{tenantOid} "
            + "AND status = 'ACTIVE' AND expires_at > #{now} "
            + "ORDER BY product_code, username, acquired_at")
    java.util.List<LicenseSession> selectActiveByTenant(@Param("tenantOid") String tenantOid,
                                                        @Param("now") java.time.LocalDateTime now);

    @Override
    @Select("SELECT COUNT(DISTINCT username) FROM " + TABLE
            + " WHERE tenant_oid = #{tenantOid} AND product_code = #{productCode} "
            + "AND status = 'ACTIVE' AND expires_at > #{now}")
    int countActiveUsers(@Param("tenantOid") String tenantOid,
                         @Param("productCode") String productCode,
                         @Param("now") java.time.LocalDateTime now);

    @Override
    @Update("UPDATE " + TABLE + " SET status = 'EXPIRED', updated_at = #{now} "
            + "WHERE tenant_oid = #{tenantOid} AND product_code = #{productCode} "
            + "AND status = 'ACTIVE' AND expires_at <= #{now}")
    int expireStale(@Param("tenantOid") String tenantOid,
                    @Param("productCode") String productCode,
                    @Param("now") java.time.LocalDateTime now);

    @Override
    @Update("UPDATE " + TABLE + " SET status = 'RELEASED', updated_at = #{now}, updater = #{updater} "
            + "WHERE session_token = #{sessionToken} AND status = 'ACTIVE'")
    int releaseByToken(@Param("sessionToken") String sessionToken,
                       @Param("now") java.time.LocalDateTime now,
                       @Param("updater") String updater);
}
