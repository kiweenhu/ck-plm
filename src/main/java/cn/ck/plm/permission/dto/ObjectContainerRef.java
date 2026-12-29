/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.dto;

/**
 * 业务对象所属容器的解析结果（objectOid → containerOid / containerType）。
 */
public class ObjectContainerRef {

    private String containerOid;
    private String containerType;
    /** 对象自身的软类型编码（ck_type_definition.code），用于按「授权对象」过滤 */
    private String objectTypeCode;

    public String getContainerOid() { return containerOid; }
    public void setContainerOid(String containerOid) { this.containerOid = containerOid; }

    public String getContainerType() { return containerType; }
    public void setContainerType(String containerType) { this.containerType = containerType; }

    public String getObjectTypeCode() { return objectTypeCode; }
    public void setObjectTypeCode(String objectTypeCode) { this.objectTypeCode = objectTypeCode; }
}
