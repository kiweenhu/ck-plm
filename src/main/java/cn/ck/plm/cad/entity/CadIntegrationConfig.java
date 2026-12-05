/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.cad.entity;

import cn.ck.plm.base.entity.BaseEntity;
import cn.ck.plm.base.entity.TenantEntity;

/**
 * CAD 集成配置（<b>一个租户一行</b>）——「业务配置 → CAD 集成」的持久化对象。
 *
 * <p>目前承载机械设计集成口径：
 * <ul>
 *   <li>{@code autoBuildBom}：CAD 检入时是否按装配结构自动构建 Part BOM；</li>
 *   <li>{@code attributeMappings}：CAD 属性 → Part 对象属性映射，JSON 文本存一列
 *       （条目由企业自己维护，不为每个属性加数据库列）。</li>
 * </ul>
 *
 * <p>硬件设计 / 半导体集成是路线图，不放进这张表，只在前台页签展示。
 */
public class CadIntegrationConfig extends BaseEntity implements TenantEntity {

    /** CAD 检入后是否自动按装配结构构建 BOM */
    private Boolean autoBuildBom;

    /** CAD → Part 属性映射（JSON 数组文本） */
    private String attributeMappings;

    /** 租户 oid */
    private String tenantOid;

    /** 未配置时给出的默认口径：不自动构 BOM，也不预置属性映射（由管理员按需配置） */
    public static CadIntegrationConfig defaults() {
        CadIntegrationConfig config = new CadIntegrationConfig();
        config.setAutoBuildBom(Boolean.FALSE);
        config.setAttributeMappings("[]");
        return config;
    }

    public Boolean getAutoBuildBom() { return autoBuildBom; }
    public void setAutoBuildBom(Boolean autoBuildBom) { this.autoBuildBom = autoBuildBom; }

    public String getAttributeMappings() { return attributeMappings; }
    public void setAttributeMappings(String attributeMappings) { this.attributeMappings = attributeMappings; }

    public String getTenantOid() { return tenantOid; }
    public void setTenantOid(String tenantOid) { this.tenantOid = tenantOid; }
}
