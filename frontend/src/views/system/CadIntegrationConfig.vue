<template>
  <div class="cic">
    <a-tabs v-model:activeKey="activeTab" class="cic-tabs">
      <a-tab-pane key="tools">
        <template #tab><span class="cic-tab-label"><AppstoreOutlined /> 工具集成</span></template>

        <div class="cic-intro">
          <h3>当期工具集成</h3>
          <p>按设计领域分组展示。标为「已支持」的工具已接入数模检入、轻量化与结构解析链路；「规划中」为路线图。</p>
        </div>

        <a-row :gutter="14">
          <a-col v-for="group in toolGroups" :key="group.title" :xs="24" :lg="12" :xl="8">
            <a-card class="cic-group" size="small" :title="group.title">
              <template #extra><a-tag color="blue">{{ group.items.length }} 款</a-tag></template>
              <div class="cic-tool-list">
                <div v-for="tool in group.items" :key="tool.name" class="cic-tool">
                  <div class="cic-tool-head">
                    <span class="cic-tool-name">{{ tool.name }}</span>
                    <a-tag :color="tool.supported ? 'green' : 'default'" size="small">
                      {{ tool.supported ? '已支持' : '规划中' }}
                    </a-tag>
                  </div>
                  <div class="cic-tool-meta">
                    <span>{{ tool.category }}</span>
                    <span v-if="tool.extensions" class="cic-tool-ext">{{ tool.extensions }}</span>
                  </div>
                  <div v-if="tool.version" class="cic-tool-version">支持版本：{{ tool.version }}</div>
                </div>
              </div>
            </a-card>
          </a-col>
        </a-row>
      </a-tab-pane>

      <a-tab-pane key="mechanical">
        <template #tab><span class="cic-tab-label"><ToolOutlined /> 机械设计集成配置</span></template>

        <a-spin :spinning="loading">
          <a-alert
            type="info"
            show-icon
            class="cic-alert"
            message="配置作用于机械设计数模检入链路"
            description="开启自动构建 BOM 后，装配体检入会按 CAD 装配结构生成 Part BOM；属性映射决定 CAD 属性写入哪个 Part 对象字段。"
          />

          <a-card size="small" title="自动构建 BOM" class="cic-card">
            <div class="cic-setting-row">
              <div class="cic-setting-text">
                <div class="cic-setting-title">CAD 检入时自动构建 BOM</div>
                <div class="cic-setting-desc">按装配体的 member_link 结构，自动创建/更新子件与 BOM 行。</div>
              </div>
              <a-switch v-model:checked="autoBuildBom" />
            </div>
          </a-card>

          <a-card size="small" title="三维数模与 Part 对象属性映射关系" class="cic-card">
            <template #extra>
              <a-button size="small" type="dashed" @click="addMapping">
                <PlusOutlined /> 新增映射
              </a-button>
            </template>

            <a-table
              :columns="mappingColumns"
              :data-source="mappingRows"
              :pagination="false"
              size="small"
              row-key="key"
              :locale="{ emptyText: '尚未配置属性映射' }"
            >
              <template #bodyCell="{ column, record, index }">
                <template v-if="column.key === 'cadAttribute'">
                  <a-select
                    v-model:value="record.cadAttribute"
                    size="small"
                    show-search
                    option-filter-prop="label"
                    :options="groupedThreeDAttrs"
                    :loading="loadingAttrs"
                    placeholder="选择三维数模属性"
                    style="width: 100%"
                    allow-clear
                  />
                </template>
                <template v-else-if="column.key === 'partAttribute'">
                  <a-select
                    v-model:value="record.partAttribute"
                    size="small"
                    show-search
                    option-filter-prop="label"
                    :options="groupedPartAttrs"
                    :loading="loadingAttrs"
                    placeholder="选择 Part 对象属性"
                    style="width: 100%"
                    allow-clear
                  />
                </template>
                <template v-else-if="column.key === 'enabled'">
                  <a-switch v-model:checked="record.enabled" size="small" />
                </template>
                <template v-else-if="column.key === 'action'">
                  <a-button type="link" danger size="small" @click="removeMapping(index)">
                    <DeleteOutlined /> 删除
                  </a-button>
                </template>
              </template>
            </a-table>

            <div class="cic-save-row">
              <a-button type="primary" :loading="saving" @click="saveConfig">
                <SaveOutlined /> 保存配置
              </a-button>
            </div>
          </a-card>
        </a-spin>
      </a-tab-pane>

      <a-tab-pane key="hardware">
        <template #tab><span class="cic-tab-label"><ExperimentOutlined /> 硬件设计集成配置</span></template>

        <a-alert
          type="warning"
          show-icon
          class="cic-alert"
          message="该能力尚在规划中"
          description="当前版本只开放机械设计（三维 / 二维）的数模检入与轻量化；原理图、PCBA 与半导体 EDA 集成将在后续版本开放。"
        />

        <a-row :gutter="14">
          <a-col v-for="item in hardwareRoadmap" :key="item.title" :xs="24" :md="8">
            <a-card size="small" class="cic-roadmap">
              <div class="cic-roadmap-title">{{ item.title }}</div>
              <div class="cic-roadmap-desc">{{ item.desc }}</div>
              <a-tag color="default" class="cic-roadmap-tag">待开发</a-tag>
            </a-card>
          </a-col>
        </a-row>
      </a-tab-pane>
    </a-tabs>
  </div>
</template>

<script setup>
/**
 * 业务配置 → CAD 集成。
 *
 * 三个页签：工具集（机械 / 硬件 / 半导体）、机械设计集成配置（自动 BOM + 属性映射）、
 * 硬件设计集成配置（路线图占位）。机械配置一租户一行，落在 ck_cad_integration_config。
 */
import { computed, onMounted, ref } from 'vue'
import { message } from 'ant-design-vue'
import {
  AppstoreOutlined, DeleteOutlined, ExperimentOutlined,
  PlusOutlined, SaveOutlined, ToolOutlined,
} from '@ant-design/icons-vue'
import {
  getCadIntegrationConfig, updateCadIntegrationConfig,
  getTypeDefinitions, getTypeDefinition, getAttributeDefinitions, getTypeMappings,
} from '@/api'

const activeTab = ref('tools')

const toolGroups = [
  {
    title: '机械设计（三维 + 二维）',
    items: [
      { name: 'CREO', category: '三维', extensions: '.prt / .asm', supported: true, version: 'Creo Parametric 5.0' },
      { name: 'SolidWorks', category: '三维', extensions: '.sldprt / .sldasm', supported: true, version: 'SolidWorks 2022 SP2' },
      { name: 'CATIA', category: '三维', extensions: '.CATPart / .CATProduct', supported: false },
      { name: 'NX', category: '三维', extensions: '.prt', supported: false },
      { name: 'AutoCAD', category: '二维', extensions: '.dwg / .dxf', supported: false },
      { name: 'CAXA', category: '二维', extensions: '.exb / .dwg', supported: false },
    ],
  },
  {
    title: '硬件设计（原理图 + PCBA）',
    items: [
      { name: 'Altium Designer', category: '原理图 / PCBA', extensions: '.SchDoc / .PcbDoc', supported: false },
      { name: 'KiCad', category: '原理图 / PCBA', extensions: '.sch / .kicad_pcb', supported: false },
      { name: 'Cadence Allegro', category: 'PCBA', extensions: '.brd', supported: true, version: 'Cadence Allegro 17.2 ~ 17.4' },
      { name: 'OrCAD', category: '原理图', extensions: '.dsn', supported: true, version: 'OrCAD Capture 17.x' },
      { name: 'PADS', category: 'PCBA', extensions: '.sch / .pcb', supported: false },
    ],
  },
  {
    title: '半导体',
    items: [
      { name: 'Cadence Virtuoso', category: 'EDA', extensions: '.oa', supported: false },
      { name: 'Synopsys Custom Compiler', category: 'EDA', extensions: '.sch', supported: false },
      { name: 'Siemens Calibre', category: '验证', extensions: '.gds / .svrf', supported: false },
      { name: 'Keysight ADS', category: '射频仿真', extensions: '.dsn', supported: false },
    ],
  },
]

const hardwareRoadmap = [
  { title: '原理图集成', desc: '元器件符号、网络表与 Part/MPN 的关联，支持从原理图一键建 BOM。' },
  { title: 'PCBA 集成', desc: '板级结构、封装与装配关系检入，联动 MPN 与供应商信息。' },
  { title: '半导体 EDA 集成', desc: 'IP / 单元库、版图与验证数据的版本化管理与变更影响分析。' },
]

const mappingColumns = [
  { title: '三维数模属性', key: 'cadAttribute', width: 220 },
  { title: 'Part 对象属性', key: 'partAttribute', width: 220 },
  { title: '启用', key: 'enabled', width: 90 },
  { title: '操作', key: 'action', width: 100 },
]

const loading = ref(false)
const loadingAttrs = ref(false)
const saving = ref(false)
const autoBuildBom = ref(false)
const mappingRows = ref([])
const threeDAttrOptions = ref([])
const partAttrOptions = ref([])

const GROUP_LABELS = { Field: '所属根类型 Field', IBA: 'IBA', 'Own IBA': '本类型 IBA' }
function groupAttrs(options) {
  const map = new Map()
  for (const opt of options || []) {
    const group = opt.group || 'Field'
    if (!map.has(group)) map.set(group, [])
    map.get(group).push(opt)
  }
  return Array.from(map.entries())
    .sort((a, b) => ['Field', 'IBA', 'Own IBA'].indexOf(a[0]) - ['Field', 'IBA', 'Own IBA'].indexOf(b[0]))
    .map(([key, opts]) => ({ label: GROUP_LABELS[key] || key, options: opts }))
}
const groupedThreeDAttrs = computed(() => groupAttrs(threeDAttrOptions.value))
const groupedPartAttrs = computed(() => groupAttrs(partAttrOptions.value))

/**
 * 按类型加载可选属性：所属根类型 Field + 属性定义中的 IBA + 本类型 IBA。
 * 与模型配置 PageDesigner 的字段口径一致，只是这里按类型 code 取类型定义。
 */
async function loadTypeAttrs(typeCode, fallbackRootCode) {
  try {
    const treeRes = await getTypeDefinitions()
    const list = treeRes?.code === 200 ? (treeRes.data || []) : []
    const flat = []
    const walk = (nodes) => {
      for (const n of nodes || []) {
        flat.push(n)
        walk(n.children || n.childrenList || [])
      }
    }
    walk(Array.isArray(list) ? list : (list.rows || list.records || []))

    let def = flat.find((t) => t.code === typeCode)
    if (!def) {
      const res = await getTypeDefinition(typeCode)
      def = res?.code === 200 ? res.data : null
    }
    const oid = def?.oid || typeCode
    const rootCode = def?.rootTypeCode || fallbackRootCode || typeCode
    const typeKind = def?.typeKind || 'SOFT_TYPE'

    const [attrsRes, ibasRes] = await Promise.all([
      getAttributeDefinitions(rootCode, oid, typeKind),
      getTypeMappings(oid),
    ])
    const attrs = attrsRes?.code === 200 ? (attrsRes.data || []) : []
    const ibas = ibasRes?.code === 200 ? (ibasRes.data || ibasRes || []) : []

    const merged = new Map()
    const put = (opt) => merged.set(`${opt.group}:${opt.value}`, opt)
    for (const a of attrs) {
      const field = a.fieldName
      if (!field) continue
      put({
        label: `${a.displayName || field}（${field}）`,
        value: field,
        field,
        displayName: a.displayName || field,
        group: a.source === 'IBA' ? 'IBA' : 'Field',
      })
    }
    for (const m of (Array.isArray(ibas) ? ibas : [])) {
      const field = (m.ibaCode || m.ibaName || '').toLowerCase()
      if (!field) continue
      put({
        label: `${m.ibaDisplayName || m.ibaName || m.ibaCode}（${field}）`,
        value: field,
        field,
        displayName: m.ibaDisplayName || m.ibaName || m.ibaCode,
        group: 'Own IBA',
      })
    }
    return Array.from(merged.values())
  } catch {
    return []
  }
}

async function loadAttrs() {
  loadingAttrs.value = true
  try {
    const [threeD, part] = await Promise.all([
      loadTypeAttrs('THREE_D', 'ENG_DOCUMENT'),
      loadTypeAttrs('STRUCTURAL', 'PART'),
    ])
    threeDAttrOptions.value = threeD
    partAttrOptions.value = part
  } finally {
    loadingAttrs.value = false
  }
}

function normalizeRows(rows) {
  const list = Array.isArray(rows) ? rows : []
  return list.map((r, i) => ({
    key: r?.key || `mapping-${Date.now()}-${i}`,
    cadAttribute: r?.cadAttribute || '',
    partAttribute: r?.partAttribute || '',
    enabled: r?.enabled !== false,
  }))
}

async function loadConfig() {
  loading.value = true
  try {
    const res = await getCadIntegrationConfig()
    const data = res?.code === 200 ? (res.data || {}) : {}
    autoBuildBom.value = !!data.autoBuildBom
    let rows = []
    try {
      rows = JSON.parse(data.attributeMappings || '[]')
    } catch {
      rows = []
    }
    mappingRows.value = normalizeRows(rows)
  } catch {
    message.error('加载工具集成配置失败')
  } finally {
    loading.value = false
  }
}

function addMapping() {
  mappingRows.value = [...mappingRows.value, {
    key: `mapping-${Date.now()}`,
    cadAttribute: '',
    partAttribute: '',
    enabled: true,
  }]
}

function removeMapping(index) {
  mappingRows.value = mappingRows.value.filter((_, i) => i !== index)
}

async function saveConfig() {
  saving.value = true
  try {
    const mappings = mappingRows.value
      .filter((r) => r.cadAttribute?.trim() || r.partAttribute?.trim())
      .map(({ cadAttribute, partAttribute, enabled }) => ({
        cadAttribute: (cadAttribute || '').trim(),
        partAttribute: (partAttribute || '').trim(),
        enabled: !!enabled,
      }))
    const res = await updateCadIntegrationConfig({
      autoBuildBom: autoBuildBom.value,
      attributeMappings: JSON.stringify(mappings),
    })
    if (res?.code === 200) {
      message.success('工具集成配置已保存')
      mappingRows.value = normalizeRows(mappings)
    } else {
      message.error(res?.message || '保存工具集成配置失败')
    }
  } catch (e) {
    message.error('保存工具集成配置失败：' + (e?.message || '网络错误'))
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  loadConfig()
  loadAttrs()
})
</script>

<style scoped>
.cic-tabs :deep(.ant-tabs-nav) { margin-bottom: 12px; }
.cic-tab-label { display: inline-flex; align-items: center; gap: 6px; }
.cic-intro { margin-bottom: 14px; }
.cic-intro h3 { margin: 0 0 4px; font-size: 16px; font-weight: 600; color: #1f1f1f; }
.cic-intro p { margin: 0; font-size: 12px; color: #8c8c8c; }
.cic-group { margin-bottom: 14px; }
.cic-tool-list { display: flex; flex-direction: column; gap: 8px; }
.cic-tool { padding: 8px 10px; border: 1px solid #f0f0f0; border-radius: 6px; background: #fafafa; }
.cic-tool-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.cic-tool-name { font-size: 13px; font-weight: 600; color: #262626; }
.cic-tool-meta { display: flex; gap: 10px; margin-top: 4px; font-size: 11px; color: #8c8c8c; }
.cic-tool-ext { color: #595959; }
.cic-tool-version { margin-top: 6px; font-size: 11px; color: #389e0d; }
.cic-alert { margin-bottom: 12px; }
.cic-card { margin-bottom: 14px; }
.cic-setting-row { display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.cic-setting-title { font-size: 13px; font-weight: 600; color: #262626; }
.cic-setting-desc { margin-top: 4px; font-size: 12px; color: #8c8c8c; }
.cic-save-row { display: flex; justify-content: flex-end; margin-top: 12px; }
.cic-roadmap { height: 100%; }
.cic-roadmap-title { font-size: 14px; font-weight: 600; color: #262626; }
.cic-roadmap-desc { margin-top: 8px; min-height: 40px; font-size: 12px; color: #8c8c8c; }
.cic-roadmap-tag { margin-top: 10px; }
</style>
