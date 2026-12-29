/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.document.controller;

import cn.ck.plm.cad.dto.ContainerCadModelVO;
import cn.ck.plm.cad.service.api.CadConvertService;
import cn.ck.plm.document.dto.EngDocMemberTreeNodeVO;
import cn.ck.plm.document.entity.EngDocMemberLink;
import cn.ck.plm.document.entity.EngineeringDocument;
import cn.ck.plm.document.entity.EngineeringDocumentIteration;
import cn.ck.plm.document.mapper.EngineeringDocumentIterationMapper;
import cn.ck.plm.document.mapper.EngineeringDocumentMapper;
import cn.ck.plm.document.service.api.EngDocStructureService;
import cn.ck.plm.iam.dto.ApiResponse;
import cn.ck.plm.permission.model.Action;
import cn.ck.plm.permission.service.impl.EngDocumentPermissionGuard;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 工程数据装配结构（member_link）查询接口。
 *
 * <p>成员链接只记录「父装配迭代 → 子件主对象」，不锁定子件版本、也不带编码 / CAD 名称 / 缩略图。
 * 本接口递归展开直接成员，并把子件主对象解析为最新迭代（检出副本回退到来源迭代），
 * 再从容器数模清单批量补全展示字段。
 */
@RestController
@RequestMapping("/api/eng-doc-structure")
public class EngDocStructureController {

    private static final int MAX_DEPTH = 20;

    private final EngDocStructureService structureService;
    private final EngineeringDocumentMapper engDocMapper;
    private final EngineeringDocumentIterationMapper iterationMapper;
    private final CadConvertService cadConvertService;
    private final EngDocumentPermissionGuard engDocGuard;

    public EngDocStructureController(EngDocStructureService structureService,
                                     EngineeringDocumentMapper engDocMapper,
                                     EngineeringDocumentIterationMapper iterationMapper,
                                     CadConvertService cadConvertService,
                                     EngDocumentPermissionGuard engDocGuard) {
        this.structureService = structureService;
        this.engDocMapper = engDocMapper;
        this.iterationMapper = iterationMapper;
        this.cadConvertService = cadConvertService;
        this.engDocGuard = engDocGuard;
    }

    /** 从 member_link 构建装配结构树。 */
    @GetMapping("/tree")
    public ApiResponse<EngDocMemberTreeNodeVO> tree(
            @RequestParam String assemblyIterationOid,
            @RequestParam(defaultValue = "10") int depth) {
        EngineeringDocumentIteration rootIteration = iterationMapper.selectByOid(assemblyIterationOid);
        if (rootIteration == null || rootIteration.getMasterOid() == null) {
            return ApiResponse.fail(404, "装配迭代不存在");
        }
        EngineeringDocument rootDoc = engDocMapper.selectByOid(rootIteration.getMasterOid());
        if (rootDoc == null) {
            return ApiResponse.fail(404, "装配主对象不存在");
        }
        if (!engDocGuard.canEngDoc(rootDoc.getOid(), Action.READ)) {
            return ApiResponse.fail(403, "没有权限查看该工程数据的装配结构");
        }

        Map<String, ContainerCadModelVO> modelMap = new HashMap<>();
        if (rootDoc.getContainerOid() != null && !rootDoc.getContainerOid().isEmpty()) {
            for (ContainerCadModelVO vo : cadConvertService.listModelsByContainer(rootDoc.getContainerOid())) {
                if (vo != null && vo.getEngDocOid() != null) {
                    modelMap.put(vo.getEngDocOid(), vo);
                }
            }
        }

        final int maxDepth = Math.max(1, Math.min(depth, MAX_DEPTH));
        EngDocMemberTreeNodeVO root = buildNode(
                rootIteration.getMasterOid(), assemblyIterationOid, modelMap,
                new HashSet<>(), 0, maxDepth);
        return ApiResponse.ok(root);
    }

    private EngDocMemberTreeNodeVO buildNode(String masterOid, String iterationOid,
                                             Map<String, ContainerCadModelVO> modelMap,
                                             Set<String> path, int depth, int maxDepth) {
        return buildNode(masterOid, iterationOid, modelMap, path, depth, maxDepth, null);
    }

    private EngDocMemberTreeNodeVO buildNode(String masterOid, String iterationOid,
                                             Map<String, ContainerCadModelVO> modelMap,
                                             Set<String> path, int depth, int maxDepth,
                                             EngDocMemberLink incomingLink) {
        EngDocMemberTreeNodeVO node = new EngDocMemberTreeNodeVO();
        node.setEngDocOid(masterOid);
        node.setIterationOid(iterationOid);
        node.setDepth(depth);

        EngineeringDocument doc = engDocMapper.selectByOid(masterOid);
        EngineeringDocumentIteration iter = iterationOid == null ? null : iterationMapper.selectByOid(iterationOid);
        ContainerCadModelVO model = modelMap.get(masterOid);

        String linkName = incomingLink == null ? null : incomingLink.getName();
        String linkStoredName = incomingLink == null ? null : incomingLink.getAsStoredChildName();
        String modelName = model == null ? null : model.getEngDocName();
        String modelFile = firstNonBlank(
                model == null ? null : model.getFileName(),
                model == null ? null : model.getStepFileName());
        String cadName = firstNonBlank(
                model == null ? null : model.getCadName(),
                modelName, doc == null ? null : doc.getName(),
                modelFile, linkName, linkStoredName);
        node.setCode(firstNonBlank(
                model == null ? null : model.getEngDocNumber(),
                doc == null ? null : doc.getNumber(),
                linkStoredName, linkName, modelFile));
        node.setCadName(cadName);
        node.setName(firstNonBlank(
                doc == null ? null : doc.getName(), modelName, cadName));
        node.setFileName(firstNonBlank(modelFile, linkStoredName, linkName));
        node.setVersion(firstNonBlank(
                model == null ? null : model.getIterationVersion(),
                iter == null ? null : iter.getVersion(),
                iter == null ? null : iter.getDisplayVersion()));
        node.setThumbnailCkfileOid(model == null ? null : model.getThumbnailCkfileOid());

        if (depth < maxDepth && masterOid != null && path.add(masterOid)) {
            List<EngDocMemberTreeNodeVO> children = new ArrayList<>();
            for (EngDocMemberLink link : structureService.childrenOf(iterationOid)) {
                String childMaster = link.getUsesMasterOid();
                if (childMaster == null || path.contains(childMaster)) {
                    continue;
                }
                EngineeringDocumentIteration childIter = iterationMapper.selectLatestByMasterOid(childMaster);
                if (childIter == null) {
                    continue;
                }
                String childIterOid = childIter.getOid();
                if (childIter.isCheckedOut() && childIter.getDerivedFromOid() != null
                        && !childIter.getDerivedFromOid().isEmpty()) {
                    childIterOid = childIter.getDerivedFromOid();
                }
                EngDocMemberTreeNodeVO child = buildNode(
                        childMaster, childIterOid, modelMap, path, depth + 1, maxDepth, link);
                child.setQuantity(link.getQuantity());
                child.setSortOrder(link.getSortOrder());
                children.add(child);
            }
            children.sort(Comparator.comparing(
                    EngDocMemberTreeNodeVO::getSortOrder,
                    Comparator.nullsLast(Integer::compareTo)));
            node.setChildren(children);
            path.remove(masterOid);
        }
        return node;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) return null;
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return v;
        }
        return null;
    }
}
