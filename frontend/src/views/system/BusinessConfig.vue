<template>
  <div class="business-config">
    <!-- 左上：业务配置中心标题 -->
    <div class="bc-header">
      <h2 class="bc-title">业务配置中心</h2>
      <p class="bc-desc">
>        集中管理软类型（SoftType）元数据与系统基础配置。涵盖类型建模、属性扩展、生命周期、版本/编码规则、
        视图布局、研发阶段模板、单位体系、分类绑定、数据字典等，支持运行时动态配置，无需重启服务或修改代码。
      </p>
    </div>

    <div class="bc-body">
      <!-- 左侧模块导航 -->
      <div class="bc-sidebar">
        <div
          v-for="mod in visibleModules"
          :key="mod.key"
          :class="['bc-module-item', { active: activeModule === mod.key }]"
          @click="switchModule(mod)"
        >
          <component :is="mod.icon" class="bc-module-icon" />
          <span class="bc-module-label">{{ mod.label }}</span>
          <span v-if="mod.badge" class="bc-module-badge">{{ mod.badge }}</span>
        </div>
      </div>

      <!-- 右侧内容区 -->
      <div class="bc-content">
        <!-- 数据模型子模块 -->
        <template v-if="activeModule === 'datamodel'">
          <!-- bc-page-fill：只有 TypePage 需要"撑满容器 + 内部滚动"，
               加这个类是为了让它专属样式（见 style 底部 :deep(.bc-page-fill …)）
               不再误伤同样以 .st-page 为根类名的其它页面（如研发阶段模板） -->
          <div class="bc-embedded-page bc-page-fill">
            <TypePage />
          </div>
        </template>

        <!-- 角色定义子模块 -->
        <!-- 版本规则子模块 -->
        <template v-else-if="activeModule === 'versionrule'">
          <div class="bc-embedded-page">
            <VersionRuleConfig />
          </div>
        </template>

        <!-- 生命周期子模块 -->
        <template v-else-if="activeModule === 'lifecycle'">
          <div class="bc-embedded-page">
            <LifecycleConfig />
          </div>
        </template>

        <!-- 视图定义子模块 -->
        <template v-else-if="activeModule === 'view'">
          <div class="bc-embedded-page">
            <ViewConfig />
          </div>
        </template>

        <!-- 编码规则子模块 -->
        <template v-else-if="activeModule === 'numberrule'">
          <div class="bc-embedded-page">
            <NumberRuleConfig />
          </div>
        </template>

        <!-- 模板管理子模块 -->
        <template v-else-if="activeModule === 'stagetemplate'">
          <div class="bc-embedded-page">
            <StageTemplateConfig />
          </div>
        </template>

        <!-- 流程表单子模块 -->
        <template v-else-if="activeModule === 'formtemplate'">
          <div class="bc-embedded-page">
            <FormTemplateConfig />
          </div>
        </template>

        <!-- 平台成员子模块 -->
        <template v-else-if="activeModule === 'platform'">
          <div class="bc-embedded-page">
            <PlatformMemberConfig />
          </div>
        </template>

        <!-- 单位配置子模块 -->
        <template v-else-if="activeModule === 'unit'">
          <div class="bc-embedded-page">
            <UnitConfig />
          </div>
        </template>

        <!-- 元器件库分类子模块 -->
        <template v-else-if="activeModule === 'componentlib'">
          <div class="bc-embedded-page">
            <ResourceLibraryCategoryConfig />
          </div>
        </template>

        <!-- 工具集成子模块：工具集 / 机械设计集成配置 / 硬件设计集成配置（规划中） -->
        <template v-else-if="activeModule === 'cad'">
          <div class="bc-embedded-page">
            <CadIntegrationConfig />
          </div>
        </template>

        <!-- 轻量化转换子模块：转换器对接参数（库表 ck_cad_forge_config，改完即生效） -->
        <template v-else-if="activeModule === 'lightweight'">
          <div class="bc-embedded-page">
            <LightweightConfig />
          </div>
        </template>


        <!-- 占位模块 -->
        <template v-else>
          <div class="bc-placeholder">
            <component :is="activeModDef?.icon" :style="{ fontSize: '48px', color: '#bfbfbf' }" />
            <h3>{{ activeModDef?.label }}</h3>
            <p>{{ activeModDef?.desc }}</p>
            <a-tag color="processing">规划中</a-tag>
          </div>
        </template>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useUserStore } from '@/stores/user'
import {
  ClusterOutlined,
  BookOutlined,
  CompassOutlined,
  ToolOutlined,
  ThunderboltOutlined,
  TeamOutlined,
  NumberOutlined,
  BarcodeOutlined,
  RetweetOutlined,
  EyeOutlined,
  RocketOutlined,
  ApiOutlined,
  FormOutlined,
} from '@ant-design/icons-vue'
import TypePage from '@/views/system/TypePage.vue'
import VersionRuleConfig from '@/views/system/VersionRuleConfig.vue'
import PlatformMemberConfig from '@/views/system/PlatformMemberConfig.vue'
import NumberRuleConfig from '@/views/system/NumberRuleConfig.vue'
import LifecycleConfig from '@/views/system/LifecycleConfig.vue'
import ViewConfig from '@/views/system/ViewConfig.vue'
import StageTemplateConfig from '@/views/system/StageTemplateConfig.vue'
import FormTemplateConfig from '@/views/system/FormTemplateConfig.vue'
import UnitConfig from '@/views/system/UnitConfig.vue'
import ResourceLibraryCategoryConfig from '@/views/system/ResourceLibraryCategoryConfig.vue'
import LightweightConfig from '@/views/system/LightweightConfig.vue'
import CadIntegrationConfig from '@/views/system/CadIntegrationConfig.vue'
import { getOnboardingState } from '@/api'

// ---- 模块定义 ----
const modules = [
  // 方法论排在最前：企业先定「按什么方法论干活」，再谈模型 / 生命周期等基础配置
  { key: 'stagetemplate', label: '方法论配置', icon: RocketOutlined,    desc: '方法论内容：研发阶段 / 交付件 / 阶段门 / 评审 / 检查规则 / 问题类型 / 指标 / 驾驶舱，八类按页签组织。由行业包按企业所选方法论装入企业一份，可在此裁剪（含停用）—— 导航项按实际导入的方法论显名（如 IPD 方法论）' },
  { key: 'datamodel',  label: '模型定义',     icon: ClusterOutlined,    desc: '业务对象建模、属性定义、IBA 软属性扩展与关系映射' },
  { key: 'lifecycle',  label: '生命周期',     icon: RetweetOutlined,    desc: '定义对象生命周期阶段、状态与流转规则，含审批流程集成' },
  { key: 'view',       label: '视图定义',     icon: EyeOutlined,        desc: '按业务角色定义数据视图，控制字段可见性与布局切换' },
  { key: 'versionrule',label: '版本规则',    icon: NumberOutlined,     desc: '大版本/小版本编码模板，含 CheckIn/CheckOut 版本号生成策略' },
  { key: 'numberrule',  label: '编码规则',    icon: BarcodeOutlined,    desc: '物料、文档等业务对象的编码段组合模板，支持分类码与流水号' },
  { key: 'formtemplate', label: '流程表单',   icon: FormOutlined,       desc: '流程节点办理表单：内置表单启动时自动登记；同一节点类型可挂多张模板（含企业自定义），流程节点按需选用' },
  { key: 'platform',   label: '平台成员',     icon: TeamOutlined,       desc: '平台级角色（管理员/企业管理员）成员分配与管理' },
  { key: 'dict',       label: '数据字典',     icon: BookOutlined,       desc: '枚举值、代码表与标准化参考数据集中维护' },
  { key: 'unit',       label: '单位配置',     icon: CompassOutlined,    desc: '计量单位体系定义，含量纲类型、SI 标准、换算系数与偏移量' },
  // 与资源库相关的配置统一收在「资源库配置」里，按页签分（分类绑定 / 通用件阈值…），不再各占一个导航项
  { key: 'componentlib', label: '资源库配置', icon: ApiOutlined,       desc: '资源库相关配置：分类根节点绑定（元器件库/标准件库/通用件库）、通用件阈值与认定流程等，按页签组织' },
  { key: 'cad',        label: '工具集成',     icon: ToolOutlined,       desc: '工具集成（机械 / 硬件 / 半导体）、机械设计集成配置（自动构建 BOM + CAD→Part 属性映射）与硬件设计集成路线图' },
  { key: 'lightweight',label: '轻量化转换',   icon: ThunderboltOutlined,desc: '数模转换队列（排队位次 / 当前阶段 / 失败原因）与转换服务对接配置（地址、超时、回调令牌、看门狗），按页签组织' },
]

const userStore = useUserStore()
const isPlatformAdmin = computed(() => userStore.roles?.includes('PLATFORM_ADMIN'))

// ---- 导航项按企业实际导入的方法论显名（IPD 方法论 / MILITARY 方法论…）----
// 用词说明：这一项底下是"八类"方法论内容（研发阶段 / 交付件 / 阶段门 / 评审 / 检查规则 /
// 问题类型 / 指标 / 驾驶舱），不是"一个模板"，故不用「模板」二字；平台对这一概念的既有用词
// 就是「方法论」（devMethodCode、引导页"研发方法论 IPD"）。
// 口径：GET /api/onboarding/state 的 devMethodCode —— 引导页选定、平台权威；
// 它与八类模板的 industry 同源（ck_stage_template.industry 就是它），所以菜单名与内容永远一致。
// 未引导 / 取不到 / 无权限 → 静默退回通用的「方法论配置」：导航不能因取数失败破相。
const methodology = ref('')
async function loadMethodology() {
  try {
    const res = await getOnboardingState()
    if (res.code === 200 && res.data) {
      methodology.value = res.data.devMethodCode || ''
    }
  } catch { /* 静默：拿不到就用通用名 */ }
}
onMounted(loadMethodology)

// 过滤后的模块列表：平台成员仅平台管理员可见
const visibleModules = computed(() => {
  const list = isPlatformAdmin.value
    ? modules
    : modules.filter(m => m.key !== 'platform')
  return list.map(m => m.key === 'stagetemplate' && methodology.value
    ? { ...m, label: `${methodology.value} 方法论` }
    : m)
})

// 深链：/org/config?module=versionrule（版本规则用尽的通知点进来直接落在对应页签）
const route = useRoute()
const moduleFromQuery = () => {
  const key = route.query.module
  return typeof key === 'string' && modules.some(m => m.key === key) ? key : ''
}
const activeModule = ref(moduleFromQuery() || 'datamodel')
// 已经停留在本页时再点通知，组件不会重建，靠 watch 切页签
watch(() => route.query.module, () => {
  const key = moduleFromQuery()
  if (key) activeModule.value = key
})
const activeModDef = computed(() => modules.find(m => m.key === activeModule.value))

function switchModule(mod) {
  activeModule.value = mod.key
}
</script>

<style scoped>
.business-config {
  margin: -24px;        /* 抵消 layout-content 的 padding */
  height: calc(100vh - 56px - 32px);
  display: flex;
  flex-direction: column;
}

/* ===== 顶栏 ===== */
.bc-header {
  padding: 16px 24px;
  border-bottom: 1px solid #f0f0f0;
  background: #fff;
  flex-shrink: 0;
}
.bc-title {
  margin: 0 0 4px 0;
  font-size: 18px;
  font-weight: 600;
  color: #1a1a2e;
}
.bc-desc {
  margin: 0;
  font-size: 13px;
  color: #8c8c8c;
  line-height: 1.5;
}

/* ===== 主体 ===== */
.bc-body {
  flex: 1;
  display: flex;
  overflow: hidden;
}

/* ===== 左侧模块导航 ===== */
.bc-sidebar {
  width: 200px;
  flex-shrink: 0;
  background: #fafafa;
  border-right: 1px solid #f0f0f0;
  padding: 8px 0;
  overflow-y: auto;
}
.bc-module-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 20px;
  cursor: pointer;
  color: #595959;
  font-size: 14px;
  transition: all 0.2s;
  border-left: 3px solid transparent;
  position: relative;
}
.bc-module-item:hover {
  background: #e6f4ff;
  color: #1677ff;
}
.bc-module-item.active {
  background: #e6f4ff;
  color: #1677ff;
  font-weight: 500;
  border-left-color: #1677ff;
}
.bc-module-icon {
  font-size: 16px;
  flex-shrink: 0;
}
.bc-module-label {
  flex: 1;
}
.bc-module-badge {
  background: #1677ff;
  color: #fff;
  font-size: 11px;
  border-radius: 10px;
  padding: 0 6px;
  height: 18px;
  line-height: 18px;
  min-width: 18px;
  text-align: center;
}

/* ===== 右侧内容 ===== */
.bc-content {
  flex: 1;
  min-height: 0;      /* 允许收缩：保证内嵌页 height:100% 能解析出确定高度，从而内部滚动生效 */
  overflow: auto;
  background: #fff;
}

/* 占位模块样式 */
.bc-placeholder {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  height: 100%;
  gap: 12px;
  color: #8c8c8c;
}
.bc-placeholder h3 {
  margin: 0;
  font-size: 20px;
  color: #434343;
}
.bc-placeholder p {
  margin: 0;
  font-size: 14px;
  color: #8c8c8c;
}

/* 工作流 tabs */
/* 「数据模型」（TypePage）专属：撑满容器、由页面内部滚动。
   必须限定在 .bc-page-fill（只加在 datamodel 的容器上）：
   此前写成 :deep(.st-page)，而「研发阶段模板」的根类名同样是 .st-page ——
   被连带设成 height:100% + overflow:hidden 后，该页既没有滚动条、下半截还被裁掉。 */
.bc-content :deep(.bc-page-fill .st-page) { height: 100%; min-height: 0; overflow: hidden; }
.bc-content :deep(.bc-page-fill .st-body) { flex: 1; min-height: 0; overflow: hidden; }
.bc-content :deep(.bc-page-fill .st-tree-panel) { min-height: 0; max-height: 100%; }
.bc-content :deep(.bc-page-fill .st-tree-spin) { min-height: 0; overflow-y: auto; }

/* 嵌入子页面通用样式
   2026-10-12 二次修订（同日内第二次）：恢复 height:100%。
   · 上一版为修"资源库配置页没有滚动条"，把它连同 overflow:auto 一起删成"自然高度"——
     但**撑满型**子页（生命周期 / 视图定义 / 单位配置…：根类自带 height:100%，表格用 DataTable
     的 stretch 模式）因此失去确定的高度参照 → 表格塌成一两行、下方大片空白（用户截图反馈：
     "生命周期状态清单没有获取本租户的状态清单"，实为表格高度塌陷，数据本身是好的）。
   · 现在的组合两头兼顾：
       height:100%    → 撑满型页面拿到确定高度（表格正常撑开、表体内部滚动条生效）；
       不设 overflow  → 自然高型页面（资源库配置）内容溢出到 .bc-content，由它那条外层滚动条兜住。
     即：撑满型自己滚、自然型交给外层 —— 两种页面各得其所，且各自只有一条滚动条。 */
.bc-embedded-page {
  height: 100%;
  padding: 16px 24px;
}
</style>
