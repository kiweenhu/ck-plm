/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.model;

/**
 * 容器权限的 6 个业务动作（不减到更多：不设属性级 / 状态级权限位）。
 *
 * <p>对应方案第二节「权限位」：{@code read / edit / create / delete / checkout / download}。
 */
public enum Action {
    /** 查看元数据与详情 */
    READ,
    /** 下载源文件 / 图纸 */
    DOWNLOAD,
    /** 在容器内创建对象 */
    CREATE,
    /** 编辑已有对象 */
    EDIT,
    /** 检出（与检出锁机制对接） */
    CHECKOUT,
    /** 删除对象 */
    DELETE
}
