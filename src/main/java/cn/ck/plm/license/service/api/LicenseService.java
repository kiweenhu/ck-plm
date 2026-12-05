/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.license.service.api;

import cn.ck.plm.license.dto.LicenseKeyClaims;
import cn.ck.plm.license.entity.LicenseEntitlement;
import cn.ck.plm.license.entity.LicenseSession;

import java.util.List;
import java.util.Map;

/** CK-PLM 后端 License 认证：验签、授权入库、并发会话。 */
public interface LicenseService {

    LicenseKeyClaims parseAndVerify(String licenseKey);

    Map<String, Object> parseResponse(String licenseKey);

    LicenseEntitlement saveEntitlement(String licenseKey, String note);

    Map<String, Object> acquire(String productCode, String clientId);

    Map<String, Object> renew(String sessionToken);

    void release(String sessionToken);

    Map<String, Object> status(String productCode);

    List<LicenseEntitlement> listEntitlements();

    List<LicenseSession> listActiveSessions(String productCode);
}
