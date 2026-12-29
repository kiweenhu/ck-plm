/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.product.service.impl;

import cn.ck.plm.permission.model.Action;
import cn.ck.plm.permission.service.api.PermissionService;
import cn.ck.plm.product.entity.ProductLine;
import cn.ck.plm.product.entity.ProductModel;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 产品系列 / 型号的团队可见性 —— <b>已收敛为 {@link PermissionService} 的薄封装</b>（2026-12 权限体系收敛）。
 *
 * <p>原来这里内嵌的「管理员豁免 + 团队可见性 + 祖先补齐」逻辑已迁入
 * {@code PermissionService}，本类只保留既有调用方需要的签名，保证
 * 「谁能看到什么」只有一个真源、不再出现系列/型号与业务对象两套口径。
 *
 * <p>口径随租户灰度开关 {@code CONTAINER_PERMISSION}：
 * <ul>
 *   <li>开关关闭：保持原行为（管理员看全部；系列看本团队 + 祖先补齐；型号看本型号团队或父系列/祖先系列团队）；</li>
 *   <li>开关开启：按容器授权模型（{@code ck_container_grant} + 过渡期团队角色）单向继承判定。</li>
 * </ul>
 */
@Component
public class ProductTeamVisibility {

    private final PermissionService permissionService;

    public ProductTeamVisibility(PermissionService permissionService) {
        this.permissionService = permissionService;
    }

    /** 当前用户是否管理员（读不到用户 / 角色异常一律按非管理员处理） */
    public boolean isAdmin() {
        return permissionService.isAdmin();
    }

    /**
     * 当前用户可见的容器 oid 集合；返回 {@code null} 表示不限制（管理员）。
     *
     * <p>方法名沿用历史（系列可见集）；返回集合实际包含可见的系列 / 型号 / 资源库容器，
     * 调用方按 oid 做包含判断 —— 各表 oid 全局唯一，不会串。
     */
    public Set<String> visibleLineOids() {
        if (permissionService.isAdmin()) {
            return null;
        }
        return permissionService.visibleContainerOids(Action.READ);
    }

    /** 过滤系列列表（管理员 / 不限制时原样返回） */
    public List<ProductLine> filterLines(List<ProductLine> lines) {
        if (lines == null) {
            return null;
        }
        Set<String> visible = visibleLineOids();
        if (visible == null) {
            return lines;
        }
        List<ProductLine> result = new ArrayList<>();
        for (ProductLine pl : lines) {
            if (pl != null && visible.contains(pl.getOid())) {
                result.add(pl);
            }
        }
        return result;
    }

    /** 过滤型号列表（管理员 / 不限制时原样返回） */
    public List<ProductModel> filterModels(List<ProductModel> models) {
        if (models == null || models.isEmpty()) {
            return models;
        }
        Set<String> visible = visibleLineOids();
        if (visible == null) {
            return models;
        }
        List<ProductModel> result = new ArrayList<>();
        for (ProductModel model : models) {
            if (model != null && visible.contains(model.getOid())) {
                result.add(model);
            }
        }
        return result;
    }
}
