/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.mapper;

import cn.ck.plm.permission.entity.ContainerGrant;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 容器授权（{@code ck_container_grant}）数据访问接口。
 *
 * <p>授权按「容器 × 角色」维护，不针对具体用户；用户通过自身角色匹配授权。
 *
 * <p>一律<b>显式</b>带 {@code tenant_oid}（与 ResourceContainerMapper 同口径）：
 * 拦截器一旦看见 SQL 已含 {@code tenant_oid =} 就会跳过自动注入，避免上下文缺失时跨租户读写。
 */
public interface ContainerGrantMapper {

    List<ContainerGrant> selectByContainer(@Param("tenantOid") String tenantOid,
                                           @Param("containerOid") String containerOid);

    /** 当前租户全部容器授权（判定时按用户角色匹配） */
    List<ContainerGrant> selectAll(@Param("tenantOid") String tenantOid);

    ContainerGrant selectByOid(@Param("tenantOid") String tenantOid,
                               @Param("oid") String oid);

    ContainerGrant selectByUnique(@Param("tenantOid") String tenantOid,
                                  @Param("containerOid") String containerOid,
                                  @Param("roleCode") String roleCode,
                                  @Param("objectTypeCode") String objectTypeCode);

    int insert(ContainerGrant grant);

    int deleteByOid(@Param("tenantOid") String tenantOid, @Param("oid") String oid);
}
