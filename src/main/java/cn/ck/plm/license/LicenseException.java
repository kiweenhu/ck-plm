/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.license;

/** License 业务异常，code 直接映射到 ApiResponse.code。 */
public class LicenseException extends RuntimeException {

    private final int code;

    public LicenseException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
