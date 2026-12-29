/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.mapper;

import cn.ck.plm.permission.dto.ContainerNode;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 容器树元数据读取（权限判定用）—— 三张容器表的统一投影。
 *
 * <p>不改动既有实体 Mapper 的列清单（它们没映射 {@code inherit_disabled} 等新列），
 * 单独用轻量查询取「oid / 类型 / 父容器 / 团队 / 是否关闭继承」。
 *
 * <p>系列 / 型号查询不显式写 {@code tenant_oid}，依赖 {@code TenantStatementInterceptor}
 * 注入当前租户条件；资源库查询与既有 {@code ResourceContainerMapper} 同口径显式传租户。
 */
public interface ContainerMetaMapper {

    List<ContainerNode> selectAllProductLines();

    List<ContainerNode> selectAllProductModels();

    List<ContainerNode> selectAllResourceContainers(@Param("tenantOid") String tenantOid);

    ContainerNode selectProductLineByOid(@Param("oid") String oid);

    ContainerNode selectProductModelByOid(@Param("oid") String oid);

    ContainerNode selectResourceContainerByOid(@Param("oid") String oid,
                                               @Param("tenantOid") String tenantOid);
}
