/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.document.dto;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 装配成员树节点（来自 ck_eng_doc_member_link）。
 *
 * <p>一个节点 = 一个工程数据主对象在某装配版本中的使用关系。成员链接只指向主对象，
 * 版本取该主对象的最新迭代（检出副本回退到来源迭代），编码 / CAD 名称 / 文件名 / 缩略图
 * 从容器数模清单批量补全。
 */
public class EngDocMemberTreeNodeVO {

    private String engDocOid;
    private String iterationOid;
    private String code;
    private String cadName;
    private String name;
    private String fileName;
    private String version;
    private String thumbnailCkfileOid;
    private BigDecimal quantity;
    private Integer sortOrder;
    private int depth;
    private List<EngDocMemberTreeNodeVO> children = new ArrayList<>();

    public String getEngDocOid() { return engDocOid; }
    public void setEngDocOid(String engDocOid) { this.engDocOid = engDocOid; }

    public String getIterationOid() { return iterationOid; }
    public void setIterationOid(String iterationOid) { this.iterationOid = iterationOid; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getCadName() { return cadName; }
    public void setCadName(String cadName) { this.cadName = cadName; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }

    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }

    public String getThumbnailCkfileOid() { return thumbnailCkfileOid; }
    public void setThumbnailCkfileOid(String thumbnailCkfileOid) { this.thumbnailCkfileOid = thumbnailCkfileOid; }

    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }

    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }

    public int getDepth() { return depth; }
    public void setDepth(int depth) { this.depth = depth; }

    public List<EngDocMemberTreeNodeVO> getChildren() { return children; }
    public void setChildren(List<EngDocMemberTreeNodeVO> children) { this.children = children; }
}
