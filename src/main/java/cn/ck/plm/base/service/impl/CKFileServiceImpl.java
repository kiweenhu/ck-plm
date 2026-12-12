/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 */

package cn.ck.plm.base.service.impl;

import cn.ck.plm.base.entity.CKFile;
import cn.ck.plm.base.mapper.CKFileMapper;
import cn.ck.plm.base.service.api.CKFileService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CKFile 服务实现。
 */
@Service
public class CKFileServiceImpl implements CKFileService {

    private final CKFileMapper ckFileMapper;

    public CKFileServiceImpl(CKFileMapper ckFileMapper) {
        this.ckFileMapper = ckFileMapper;
    }

    @Override
    @Transactional
    public CKFile create(CKFile file) {
        ckFileMapper.insert(file);
        return file;
    }

    @Override
    @Transactional
    public CKFile update(CKFile file) {
        if (file == null || file.getOid() == null) return file;
        ckFileMapper.update(file);
        return file;
    }

    @Override
    public CKFile findByOid(String oid) {
        if (oid == null) return null;
        return ckFileMapper.selectByOid(oid);
    }

    @Override
    public java.util.Map<String, String> findDigests(java.util.List<String> oids) {
        java.util.Map<String, String> result = new java.util.HashMap<>();
        if (oids == null || oids.isEmpty()) return result;
        java.util.List<String> valid = new java.util.ArrayList<>();
        for (String o : oids) if (o != null && !o.isEmpty()) valid.add(o);
        if (valid.isEmpty()) return result;
        // 分段查询，避免 IN 参数过多（PostgreSQL 上限约 65535，这里按 500 分批）
        for (int from = 0; from < valid.size(); from += 500) {
            java.util.List<String> batch = valid.subList(from, Math.min(from + 500, valid.size()));
            for (java.util.Map<String, Object> row : ckFileMapper.selectDigestsByOids(batch)) {
                Object oid = row.get("oid");
                Object digest = row.get("digest");
                if (oid != null) result.put(String.valueOf(oid), digest == null ? null : String.valueOf(digest));
            }
        }
        return result;
    }

    @Override
    @Transactional
    public boolean delete(String oid) {
        if (oid == null) return false;
        CKFile existing = ckFileMapper.selectByOid(oid);
        if (existing == null) return false;
        ckFileMapper.deleteByOid(oid);
        return true;
    }
}
