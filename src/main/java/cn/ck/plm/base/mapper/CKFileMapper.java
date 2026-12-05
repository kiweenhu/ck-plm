/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.base.mapper;

import cn.ck.plm.base.entity.CKFile;

/**
 * CKFile 文件存储数据访问接口，定义数据库无关的持久化契约。
 */
public interface CKFileMapper {

    int insert(CKFile file);

    int update(CKFile file);

    int deleteByOid(String oid);

    CKFile selectByOid(String oid);

    /** 批量查询完整文件元数据，保持传入 oid 顺序由调用方决定 */
    java.util.List<CKFile> selectByOids(java.util.List<String> oids);

    /** 批量查询文件指纹：返回 [{oid, digest}, ...]，消除 N+1 单条查询 */
    java.util.List<java.util.Map<String, Object>> selectDigestsByOids(
            java.util.List<String> oids);
}
