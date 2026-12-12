/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu
 */

package cn.ck.plm.ecad.mapper;

import cn.ck.plm.ecad.entity.EcadVisualization;
import cn.ck.plm.ecad.entity.EcadVisualizationPage;

import java.util.List;

/**
 * ECAD 原理图在线浏览（{@code ck_ecad_visualization} / {@code ck_ecad_visualization_page}）数据访问接口。
 */
public interface EcadVisualizationMapper {

    /** 新增浏览记录 */
    int insert(EcadVisualization visualization);

    /** 按 oid 查询 */
    EcadVisualization selectByOid(String oid);

    /** 按迭代查询（一次迭代只有一份） */
    EcadVisualization selectByIterationOid(String iterationOid);

    /** 按原理图查询最近一份 */
    EcadVisualization selectLatestBySchematic(String schematicOid);

    /** 删除某迭代的全部页 */
    int deletePagesByIteration(String iterationOid);

    /** 删除某迭代的旧浏览记录 */
    int deleteByIterationOid(String iterationOid);

    /** 新增一页 */
    int insertPage(EcadVisualizationPage page);

    /** 按浏览记录列页（按页序升序） */
    List<EcadVisualizationPage> selectPages(String visualizationOid);

    /** 删除某浏览记录的全部页 */
    int deletePages(String visualizationOid);
}
