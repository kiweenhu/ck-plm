/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu
 */

package cn.ck.plm.ecad.mapper;

import cn.ck.plm.ecad.entity.PcbVisualization;

/**
 * PCB 布局图轻量化（{@code ck_pcb_visualization}）数据访问接口。
 */
public interface PcbVisualizationMapper {

    /** 新增轻量化记录 */
    int insert(PcbVisualization visualization);

    /** 按 oid 查询 */
    PcbVisualization selectByOid(String oid);

    /** 按迭代查询（一次迭代只有一份） */
    PcbVisualization selectByIterationOid(String iterationOid);

    /** 按工程数据查询最近一份 */
    PcbVisualization selectLatestByEngDocument(String engDocumentOid);

    /** 删除某迭代的旧记录（重复上传覆盖） */
    int deleteByIterationOid(String iterationOid);
}
