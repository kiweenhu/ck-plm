/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 */
package cn.ck.plm.checkout.service.api;

import cn.ck.plm.checkout.dto.CheckoutVO;

import java.util.List;

/**
 * 检出提供者 —— 每种实体类型实现此接口，统一处理检出查询和检出操作。
 *
 * <p>扩展方式：新增实体类型时，实现此接口并声明为 Spring Bean，
 * CheckoutService 和 CheckoutOperationServiceImpl 会自动发现并路由。
 */
public interface CheckoutProvider {

    /** 实体类型标识（如 DOCUMENT、PART） */
    String getEntityType();

    /** 实体类型中文名（如 文档、零部件） */
    String getEntityTypeName();

    /** 查询指定用户检出的所有该类型实体 */
    List<CheckoutVO> findCheckedOutByUser(String userOid);

    /**
     * 该类型是否在「我的检出」列表里单列。
     *
     * <p>默认列出。若某类对象的检出状态只是另一份平台对象的镜像（如 ECAD 原理图检出时
     * 同步把关联的工程数据也锁上，列表由工程数据那一行代表），覆盖为 false，
     * 避免同一个逻辑对象在列表里出现两行。
     */
    default boolean listedInMyCheckouts() {
        return true;
    }

    /** 执行检出操作 */
    void checkout(String entityOid, String comment, String user);

    /** 检入（解除检出锁定，将检出的工作副本保存为新的正式版本） */
    void checkin(String entityOid, String user);

    /** 取消检出（撤销检出，不保留修改） */
    void undoCheckout(String entityOid, String user);

    /**
     * 取消单个实体的检出（不级联子件）。检入流程中「未修改」模型使用，
     * 避免级联撤销把其它已修改子件的检出副本一起删除。
     * 默认回退到 undoCheckout；需要非级联语义的 Provider 覆盖此方法。
     */
    default void undoCheckoutSingle(String entityOid, String user) {
        undoCheckout(entityOid, user);
    }
}
