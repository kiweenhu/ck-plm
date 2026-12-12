/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu
 */

package cn.ck.plm.ecad.service.api;

import cn.ck.plm.ecad.entity.EcadVisualization;
import cn.ck.plm.ecad.entity.EcadVisualizationPage;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/**
 * ECAD 原理图在线浏览产物的存取与查询。
 */
public interface EcadVisualizationService {

    /**
     * 保存一次检入的 HTML 图页：每页落一个 ck_file，并登记可视化记录与页明细。
     *
     * @param schematicOid 原理图 oid
     * @param iterationOid 本次检入生成的迭代 oid
     * @param pages        HTML 页（按页序）
     * @param manifestJson 页清单 JSON（index/name/fileName），可为 null
     * @param user         检入人
     * @return 登记好的可视化记录；无页时返回 null
     */
    EcadVisualization storeHtmlPages(String schematicOid, String iterationOid,
                                     List<MultipartFile> pages, String manifestJson,
                                     String user) throws IOException;

    /** 按原理图取最近一份浏览记录 */
    EcadVisualization getLatestBySchematic(String schematicOid);

    /** 按 oid 取浏览记录 */
    EcadVisualization getByOid(String oid);

    /** 列出某记录的页（按页序） */
    List<EcadVisualizationPage> listPages(String visualizationOid);
}
