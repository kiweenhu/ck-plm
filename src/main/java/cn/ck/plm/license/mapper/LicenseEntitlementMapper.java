/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.license.mapper;

import cn.ck.plm.license.entity.LicenseEntitlement;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface LicenseEntitlementMapper {

    int insert(LicenseEntitlement entitlement);

    int update(LicenseEntitlement entitlement);

    LicenseEntitlement selectForUpdate(@Param("tenantOid") String tenantOid,
                                       @Param("productCode") String productCode);

    LicenseEntitlement selectByProduct(@Param("tenantOid") String tenantOid,
                                       @Param("productCode") String productCode);

    List<LicenseEntitlement> selectByTenant(@Param("tenantOid") String tenantOid);
}
