/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.bom.mapper;

import cn.ck.plm.bom.dto.BomMaterialVO;
import cn.ck.plm.bom.entity.BomLinks;

import java.util.List;
import java.util.Map;

/**
 * BomLinks 数据访问接口，定义数据库无关的持久化契约。
 */
public interface BomLinksMapper {

    int insert(BomLinks bomLinks);

    /** 查询某父迭代下的最大行号（无行时返回 null），用于步长编号分配 */
    Integer selectMaxLineNumber(String parentIterationOid);

    int update(BomLinks bomLinks);

    int deleteByOid(String oid);

    /** 按父迭代删除其全部 BOM 行（用于撤销检出时清除检出后版本的 BOM 行） */
    int deleteByParentIterationOid(String parentIterationOid);

    /** 按父迭代 + 来源删除 BOM 行（原理图重同步只替换 ECAD 来源的行，不动手工行） */
    int deleteByParentIterationAndSource(String parentIterationOid, String source);

    BomLinks selectByOid(String oid);

    /** 按父部件迭代查询 BOM 行项（按 lineNumber 排序） */
    List<BomLinks> selectByParentIterationOid(String parentIterationOid);

    /** 按子部件查询所有引用了该部件的 BOM 行项 */
    List<BomLinks> selectByChildPartOid(String childPartOid);

    /** 按子部件精确迭代查询所有引用了该迭代的 BOM 行项 */
    List<BomLinks> selectByChildIterationOid(String childIterationOid);

    /** 批量更新 resolved_iteration_oid（非精确引用的解析缓存刷新） */
    int updateResolvedIterationOid(String oid, String resolvedIterationOid);

    List<BomLinks> selectAll();

    /**
     * 某容器（产品系列 / 型号）下<b>归属该容器的零件</b>，一行一个（最新迭代），
     * BOM 用量合计 / 引用行数 / 父件编码为补充列。
     *
     * <p>容器口径：{@code container_oid = 当前容器}，不回溯父系列 —— 型号页不混入父系列零件。
     *
     * <p>只取父件<b>最新迭代</b>上的 BOM 行：历史版本的结构已经作废，一并统计会让用量虚高。
     */
    List<BomMaterialVO> selectMaterialsByContainerOid(String containerOid);

    /**
     * 按零件 oid 集合查物料清单行 —— 用于把同名根件的 BOM 子孙补进清单。
     * 字段口径与 {@link #selectMaterialsByContainerOid(String)} 完全一致，只是不过滤容器。
     */
    List<BomMaterialVO> selectMaterialsByPartOids(List<String> partOids);

    /**
     * 通用件阈值统计：某零件在统计窗口内的 BOM 引用行数，以及沿 where-used 链向上覆盖到的
     * 不同产品型号数（父件 container_type = PRODUCT_MODEL 的 container_oid 去重）。
     *
     * @return { usageCount, modelCount }
     */
    Map<String, Object> selectGenPartUsage(String partOid, String tenantOid, Integer months);
}
