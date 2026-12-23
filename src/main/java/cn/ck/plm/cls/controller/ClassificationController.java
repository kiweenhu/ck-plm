package cn.ck.plm.cls.controller;

import cn.ck.plm.base.service.OperationActivityRecorder;
import cn.ck.plm.base.util.TenantContext;
import cn.ck.plm.base.util.UserContext;
import cn.ck.plm.cls.entity.Classification;
import cn.ck.plm.cls.entity.ClassificationIBA;
import cn.ck.plm.cls.service.api.ClassificationService;
import cn.ck.plm.cls.service.api.ClsIbaDataService;
import cn.ck.plm.iam.dto.ApiResponse;
import cn.ck.plm.iam.entity.User;
import cn.ck.plm.iam.service.api.UserService;
import cn.ck.plm.softtype.entity.IBA;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/classifications")
public class ClassificationController {

    /** 分类节点默认值使用的 entity_oid（空字符串表示非对象实例，即分类默认值） */
    private static final String DEFAULT_ENTITY_OID = "";

    private final ClassificationService classificationService;
    private final ClsIbaDataService clsIbaDataService;
    private final UserService userService;
    private final OperationActivityRecorder activityRecorder;

    public ClassificationController(ClassificationService classificationService,
                                     ClsIbaDataService clsIbaDataService,
                                     UserService userService,
                                     OperationActivityRecorder activityRecorder) {
        this.classificationService = classificationService;
        this.clsIbaDataService = clsIbaDataService;
        this.userService = userService;
        this.activityRecorder = activityRecorder;
    }

    private String getCurrentTenantOid() {
        String username = UserContext.get();
        if (username != null) {
            User user = userService.findByUsername(username);
            if (user != null && user.getTenantOid() != null) {
                return user.getTenantOid();
            }
        }
        return TenantContext.get();
    }

    // ==================== CRUD ====================

    @PostMapping
    public ApiResponse<Classification> create(@RequestBody Classification classification) {
        if (classification.getTenantOid() == null) {
            classification.setTenantOid(getCurrentTenantOid());
        }
        Classification created = classificationService.create(classification);
        recordClassificationOp("创建分类", created, classification.getOid());
        return ApiResponse.ok(created);
    }

    @PutMapping("/{oid}")
    public ApiResponse<Classification> update(@PathVariable String oid, @RequestBody Classification classification) {
        classification.setOid(oid);
        Classification updated = classificationService.update(classification);
        recordClassificationOp("更新分类", updated, oid);
        return ApiResponse.ok(updated);
    }

    @DeleteMapping("/{oid}")
    public ApiResponse<Void> delete(@PathVariable String oid) {
        try {
            Classification existing = classificationService.findByOid(oid);
            classificationService.delete(oid);
            recordClassificationOp("删除分类", existing, oid);
            return ApiResponse.ok();
        } catch (IllegalArgumentException | IllegalStateException e) {
            // 删除守卫（有子分类 / 被零组件、文档、类型绑定 / 有非空属性值）抛的就是这两种异常：
            // 它们是"能看懂、能照做"的规则拒绝，不是服务故障 —— 必须把原话带给用户，
            // 否则界面上只会弹一句"服务器错误 (500)"，用户完全不知道该怎么办。
            return ApiResponse.fail(400, e.getMessage());
        }
    }

    private void recordClassificationOp(String action, Classification classification, String fallbackOid) {
        activityRecorder.record(action,
                activityRecorder.targetNameOf(classification, fallbackOid),
                "分类", "/cls");
    }

    @GetMapping("/{oid}")
    public ApiResponse<Classification> getByOid(@PathVariable String oid) {
        return ApiResponse.ok(classificationService.findByOid(oid));
    }

    @GetMapping("/by-identifier/{identifier}")
    public ApiResponse<Classification> getByIdentifier(@PathVariable String identifier) {
        return ApiResponse.ok(classificationService.findByIdentifier(identifier));
    }

    @GetMapping
    public ApiResponse<List<Classification>> list() {
        return ApiResponse.ok(classificationService.findAll());
    }

    @GetMapping("/search")
    public ApiResponse<List<Classification>> search(@RequestParam String keyword) {
        return ApiResponse.ok(classificationService.search(keyword));
    }

    @GetMapping("/roots")
    public ApiResponse<List<Classification>> roots() {
        return ApiResponse.ok(classificationService.findRoots());
    }

    @GetMapping("/children/{parentOid}")
    public ApiResponse<List<Classification>> children(@PathVariable String parentOid) {
        return ApiResponse.ok(classificationService.findChildren(parentOid));
    }

    @GetMapping("/tree")
    public ApiResponse<List<Classification>> tree() {
        return ApiResponse.ok(classificationService.findTree());
    }

    /** 获取以 rootOid 为根的子树 */
    @GetMapping("/subtree/{rootOid}")
    public ApiResponse<Classification> subtree(@PathVariable String rootOid) {
        Classification subtree = classificationService.findSubtree(rootOid);
        if (subtree == null) return ApiResponse.fail(404, "分类不存在: " + rootOid);
        return ApiResponse.ok(subtree);
    }

    // ==================== 分类-IBA 关联 ====================
    // 注意：不能使用 /{oid}/ibas 因为会与 /{oid} 冲突
    // 使用 /cls-iba 作为独立前缀避免路径变量歧义

    /** 查询分类关联的 IBA 列表 */
    @GetMapping("/cls-iba/list/{classificationOid}")
    public ApiResponse<List<ClassificationIBA>> listIBAs(@PathVariable String classificationOid) {
        return ApiResponse.ok(classificationService.findIBAsByClassificationOid(classificationOid));
    }

    /** 查询分类未分配的 IBA */
    @GetMapping("/cls-iba/unassigned/{classificationOid}")
    public ApiResponse<List<IBA>> listUnassignedIBAs(@PathVariable String classificationOid,
                                                      @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(classificationService.findUnassignedIBAs(classificationOid, keyword));
    }

    /** 为分类分配 IBA */
    @PostMapping("/cls-iba/assign/{classificationOid}")
    public ApiResponse<ClassificationIBA> assignIba(@PathVariable String classificationOid,
                                                     @RequestBody ClassificationIBA mapping) {
        mapping.setClassificationOid(classificationOid);
        if (mapping.getTenantOid() == null) {
            mapping.setTenantOid(getCurrentTenantOid());
        }
        return ApiResponse.ok(classificationService.assignIba(mapping));
    }

    /** 批量为分类分配 IBA */
    @PostMapping("/cls-iba/batch/{classificationOid}")
    public ApiResponse<List<ClassificationIBA>> batchAssignIbas(@PathVariable String classificationOid,
                                                                  @RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        List<String> ibaOids = (List<String>) body.get("ibaOids");
        if (ibaOids == null || ibaOids.isEmpty()) {
            return ApiResponse.fail(400, "ibaOids 不能为空");
        }
        return ApiResponse.ok(classificationService.batchAssignIbas(classificationOid, ibaOids));
    }

    /** 更新 IBA 映射 */
    @PutMapping("/cls-iba/{mappingOid}")
    public ApiResponse<ClassificationIBA> updateIBAMapping(@PathVariable String mappingOid,
                                                            @RequestBody ClassificationIBA mapping) {
        mapping.setOid(mappingOid);
        return ApiResponse.ok(classificationService.updateIBAMapping(mapping));
    }

    /** 移除 IBA 关联 */
    @DeleteMapping("/cls-iba/{mappingOid}")
    public ApiResponse<Void> removeIBAMapping(@PathVariable String mappingOid) {
        classificationService.removeIBAMapping(mappingOid);
        return ApiResponse.ok();
    }

    // ==================== 分类 IBA 数据存取 ====================

    /** 获取分类的 IBA 属性值（分类节点默认值） */
    @GetMapping("/{oid}/iba-values")
    public ApiResponse<Map<String, Object>> getIBAValues(@PathVariable String oid) {
        Map<String, Object> values = clsIbaDataService.getValues(DEFAULT_ENTITY_OID, oid);
        return ApiResponse.ok(values);
    }

    /** 保存分类的 IBA 属性值（分类节点默认值，全量替换） */
    @PostMapping("/{oid}/iba-values")
    public ApiResponse<Void> saveIBAValues(@PathVariable String oid,
                                           @RequestBody Map<String, Object> values) {
        clsIbaDataService.saveValues(DEFAULT_ENTITY_OID, oid, values);
        return ApiResponse.ok();
    }

    /** 合并保存分类的 IBA 属性值（分类节点默认值，仅更新提交的字段） */
    @PutMapping("/{oid}/iba-values")
    public ApiResponse<Void> mergeIBAValues(@PathVariable String oid,
                                            @RequestBody Map<String, Object> values) {
        clsIbaDataService.mergeValues(DEFAULT_ENTITY_OID, oid, values);
        return ApiResponse.ok();
    }
}
