/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.dto;

/**
 * 容器树节点（权限判定用）—— 三张容器表（系列 / 型号 / 资源库）的公共投影。
 *
 * <p>只取判定需要的字段：oid、容器类型、父容器、团队、是否关闭继承。
 */
public class ContainerNode {

    private String oid;
    /** PRODUCT_LINE / PRODUCT_MODEL / CORP_RESOURCE */
    private String containerType;
    private String parentOid;
    private String teamOid;
    /** true = 该容器不再继承父容器授权（显式覆盖） */
    private boolean inheritDisabled;

    public String getOid() { return oid; }
    public void setOid(String oid) { this.oid = oid; }

    public String getContainerType() { return containerType; }
    public void setContainerType(String containerType) { this.containerType = containerType; }

    public String getParentOid() { return parentOid; }
    public void setParentOid(String parentOid) { this.parentOid = parentOid; }

    public String getTeamOid() { return teamOid; }
    public void setTeamOid(String teamOid) { this.teamOid = teamOid; }

    public boolean isInheritDisabled() { return inheritDisabled; }
    public void setInheritDisabled(boolean inheritDisabled) { this.inheritDisabled = inheritDisabled; }
}
