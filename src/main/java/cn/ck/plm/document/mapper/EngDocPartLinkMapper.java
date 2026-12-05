/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.document.mapper;

import cn.ck.plm.document.entity.EngDocPartLink;

import java.util.List;

/**
 * 工程数据 ↔ 零部件构建规则（{@code ck_eng_doc_part_link}）数据访问契约。
 *
 * <p>与其它 Mapper 一致：接口只声明契约，SQL 由 {@code impl/postgresql} 下的实现提供。
 * 三个查询入口对应三种典型场景：零件详情（按零件迭代）、工程文档详情（按工程文档主对象）、
 * 版本精确回溯（按工程文档迭代）。
 */
public interface EngDocPartLinkMapper {

    int insert(EngDocPartLink link);

    int update(EngDocPartLink link);

    int deleteByOid(String oid);

    EngDocPartLink selectByOid(String oid);

    /** 某个零件版本上的全部构建规则 */
    List<EngDocPartLink> selectByPartIterationOid(String partIterationOid);

    /**
     * 同一零件（主对象）下所有迭代的构建规则，<b>当前迭代的排在前面</b>。
     *
     * <p>为什么需要"带兄弟迭代"：检出会新建迭代但不复制关联（见
     * {@code PostgreSqlCadVisualizationMapper#selectModelsByPartIteration} 的说明），
     * 若只按当前迭代精确查，部件一检出/检入，CAD 描述页签就变成"暂无三维模型"——
     * 明明刚关联过。CAD 轻量化查询早已按"同主对象 + 精确命中优先"放宽，这里与它同口径。
     */
    List<EngDocPartLink> selectByPartMasterOid(String partIterationOid, String masterOid);

    /** 某份工程数据（主对象）被哪些零件版本引用 */
    List<EngDocPartLink> selectByEngDocumentOid(String engDocumentOid);

    /** 某个工程数据版本被哪些零件版本引用 */
    List<EngDocPartLink> selectByEngDocIterationOid(String engDocIterationOid);
}
