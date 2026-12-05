/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.license.mapper;

import cn.ck.plm.license.entity.LicenseSession;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface LicenseSessionMapper {

    int insert(LicenseSession session);

    int update(LicenseSession session);

    LicenseSession selectByToken(@Param("sessionToken") String sessionToken);

    List<LicenseSession> selectActiveByProduct(@Param("tenantOid") String tenantOid,
                                               @Param("productCode") String productCode,
                                               @Param("now") LocalDateTime now);

    int countActiveUsers(@Param("tenantOid") String tenantOid,
                         @Param("productCode") String productCode,
                         @Param("now") LocalDateTime now);

    int expireStale(@Param("tenantOid") String tenantOid,
                    @Param("productCode") String productCode,
                    @Param("now") LocalDateTime now);

    int releaseByToken(@Param("sessionToken") String sessionToken,
                       @Param("now") LocalDateTime now,
                       @Param("updater") String updater);
}
