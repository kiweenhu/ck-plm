/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.license.mapper.impl.postgresql;

import cn.ck.plm.license.entity.LicenseEntitlement;
import cn.ck.plm.license.mapper.LicenseEntitlementMapper;
import org.apache.ibatis.annotations.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Mapper
@ConditionalOnProperty(name = "plm.database.type", havingValue = "postgresql", matchIfMissing = true)
public interface PostgreSqlLicenseEntitlementMapper extends LicenseEntitlementMapper {

    String TABLE = "ck_license_entitlement";
    String COLS = "oid, tenant_oid, product_code, license_key, license_id, seat_count, "
            + "valid_from, valid_until, status, note, creator, created_at, updater, updated_at";
    String SELECT = "SELECT " + COLS + " FROM " + TABLE + " ";

    @Override
    @Insert("INSERT INTO " + TABLE + " (" + COLS + ") VALUES ("
            + "#{oid}, #{tenantOid}, #{productCode}, #{licenseKey}, #{licenseId}, #{seatCount}, "
            + "#{validFrom}, #{validUntil}, #{status}, #{note}, "
            + "#{creator}, #{createdAt}, #{updater}, #{updatedAt})")
    int insert(LicenseEntitlement entitlement);

    @Override
    @Update("UPDATE " + TABLE + " SET license_key = #{licenseKey}, license_id = #{licenseId}, "
            + "seat_count = #{seatCount}, valid_from = #{validFrom}, valid_until = #{validUntil}, "
            + "status = #{status}, note = #{note}, updater = #{updater}, updated_at = #{updatedAt} "
            + "WHERE oid = #{oid}")
    int update(LicenseEntitlement entitlement);

    @Results(id = "licenseEntitlementResult", value = {
            @Result(property = "oid", column = "oid"),
            @Result(property = "tenantOid", column = "tenant_oid"),
            @Result(property = "productCode", column = "product_code"),
            @Result(property = "licenseKey", column = "license_key"),
            @Result(property = "licenseId", column = "license_id"),
            @Result(property = "seatCount", column = "seat_count"),
            @Result(property = "validFrom", column = "valid_from"),
            @Result(property = "validUntil", column = "valid_until"),
            @Result(property = "status", column = "status"),
            @Result(property = "note", column = "note"),
            @Result(property = "creator", column = "creator"),
            @Result(property = "createdAt", column = "created_at"),
            @Result(property = "updater", column = "updater"),
            @Result(property = "updatedAt", column = "updated_at")
    })
    @Override
    @Select(SELECT + "WHERE tenant_oid = #{tenantOid} AND product_code = #{productCode} FOR UPDATE")
    LicenseEntitlement selectForUpdate(@Param("tenantOid") String tenantOid,
                                       @Param("productCode") String productCode);

    @Override
    @ResultMap("licenseEntitlementResult")
    @Select(SELECT + "WHERE tenant_oid = #{tenantOid} AND product_code = #{productCode}")
    LicenseEntitlement selectByProduct(@Param("tenantOid") String tenantOid,
                                       @Param("productCode") String productCode);

    @Override
    @ResultMap("licenseEntitlementResult")
    @Select(SELECT + "WHERE tenant_oid = #{tenantOid} ORDER BY product_code")
    java.util.List<LicenseEntitlement> selectByTenant(@Param("tenantOid") String tenantOid);
}
