/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.resource.mapper;

import cn.ck.plm.resource.entity.ResourceLibraryAdmin;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 企业资源库管理员清单数据访问接口（{@code ck_resource_library_admin}）。
 *
 * <p>按租户隔离：所有读写显式带 {@code tenantOid}。
 */
public interface ResourceLibraryAdminMapper {

    /** 新增一条管理员记录（重复的 (租户, 容器, 用户) 幂等忽略，返回 0） */
    int insert(ResourceLibraryAdmin admin);

    /** 移除一条管理员记录 */
    int delete(@Param("tenantOid") String tenantOid,
               @Param("containerOid") String containerOid,
               @Param("userId") String userId);

    /** 查询本租户全部资源库管理员记录（按容器 + 创建时间排序） */
    List<ResourceLibraryAdmin> selectByTenant(@Param("tenantOid") String tenantOid);

    /** 查询某用户作为管理员所在的资源库容器 oid 列表（供权限判定） */
    List<String> selectContainerOidsByUser(@Param("tenantOid") String tenantOid,
                                           @Param("userId") String userId);
}
