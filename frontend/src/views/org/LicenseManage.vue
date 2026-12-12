<template>
  <div class="license-page">
    <a-alert
      type="info"
      show-icon
      class="license-alert"
      message="网络授权情况"
      description="按产品展示授权席位数、当前占用会话与剩余席位。授权记录由管理员在此维护。"
    />

    <a-card size="small" class="license-card">
      <template #title>
        <div class="license-card-title">
          <span>授权概览</span>
          <a-select
            v-model:value="productCode"
            class="license-product-search"
            :options="productOptions"
            @change="loadAll"
          />
          <a-button size="small" @click="loadAll"><ReloadOutlined /> 刷新</a-button>
        </div>
      </template>

      <a-spin :spinning="loading">
        <a-row :gutter="12">
          <a-col :xs="24" :sm="12" :md="8" :lg="4">
            <a-card size="small" class="license-stat">
              <div class="license-stat-label">授权状态</div>
              <div class="license-stat-value">
                <a-tag :color="statusData?.licensed ? 'green' : 'red'">
                  {{
                    statusData?.licensed
                      ? (productCode === ALL_PRODUCT && statusData?.licensedProducts > 1
                        ? `已授权（${statusData.licensedProducts} 个产品）`
                        : '已授权')
                      : '未授权 / 无记录'
                  }}
                </a-tag>
              </div>
            </a-card>
          </a-col>
          <a-col :xs="24" :sm="12" :md="8" :lg="4">
            <a-card size="small" class="license-stat">
              <div class="license-stat-label">授权席位</div>
              <div class="license-stat-value">{{ statusData?.seatCount ?? 0 }}</div>
            </a-card>
          </a-col>
          <a-col :xs="24" :sm="12" :md="8" :lg="4">
            <a-card size="small" class="license-stat">
              <div class="license-stat-label">已用席位</div>
              <div class="license-stat-value">{{ statusData?.activeCount ?? 0 }}</div>
            </a-card>
          </a-col>
          <a-col :xs="24" :sm="12" :md="8" :lg="4">
            <a-card size="small" class="license-stat">
              <div class="license-stat-label">剩余席位</div>
              <div class="license-stat-value" :style="statusData?.remainingSeats === 0 ? 'color:#cf1322' : 'color:#389e0d'">
                {{ statusData?.remainingSeats ?? 0 }}
              </div>
            </a-card>
          </a-col>
          <a-col :xs="24" :sm="12" :md="8" :lg="4">
            <a-card size="small" class="license-stat">
              <div class="license-stat-label">生效区间</div>
              <div class="license-stat-value license-stat-date">
                {{ formatRange(statusData?.validFrom, statusData?.validUntil) }}
              </div>
            </a-card>
          </a-col>
          <a-col :xs="24" :sm="12" :md="8" :lg="4">
            <a-card size="small" class="license-stat">
              <div class="license-stat-label">活跃会话</div>
              <div class="license-stat-value">{{ statusData?.activeSessions?.length ?? 0 }}</div>
            </a-card>
          </a-col>
        </a-row>
      </a-spin>
    </a-card>

    <a-card size="small" class="license-card">
      <template #title>
        <div class="license-card-title">
          <span>企业授权清单</span>
          <a-button size="small" type="primary" @click="openCreate">
            <PlusOutlined /> 新增授权
          </a-button>
        </div>
      </template>
      <a-table
        :columns="entitlementColumns"
        :data-source="entitlements"
        :pagination="false"
        size="small"
        row-key="oid"
        :locale="{ emptyText: '暂无授权记录' }"
      >
        <template #bodyCell="{ column, record }">
          <template v-if="column.key === 'licenseKey'">
            <a-tooltip :title="record.licenseKey || '-'">
              <span class="license-mono">{{ record.licenseKey || '-' }}</span>
            </a-tooltip>
          </template>
          <template v-else-if="column.key === 'status'">
            <a-tag :color="licenseStatusColor(record.status)" size="small">{{ record.status || '-' }}</a-tag>
          </template>
          <template v-else-if="column.key === 'validity'">
            <span class="license-muted">{{ formatRange(record.validFrom, record.validUntil) }}</span>
          </template>
          <template v-else-if="column.key === 'action'">
            <a-button type="link" size="small" @click="openEdit(record)">编辑</a-button>
          </template>
        </template>
      </a-table>
    </a-card>

    <a-card size="small" class="license-card">
      <template #title>
        <div class="license-card-title">
          <span>活跃会话</span>
          <span class="license-muted">
            {{ productCode === ALL_PRODUCT ? '全部产品' : productCode }} · 客户端占用中的 License 会话
          </span>
        </div>
      </template>
      <a-table
        :columns="sessionColumns"
        :data-source="sessions"
        :pagination="false"
        size="small"
        row-key="oid"
        :locale="{ emptyText: '暂无活跃会话' }"
      >
        <template #bodyCell="{ column, record }">
          <template v-if="column.key === 'status'">
            <a-tag :color="record.status === 'ACTIVE' ? 'green' : 'default'" size="small">{{ record.status }}</a-tag>
          </template>
          <template v-else-if="column.key === 'time'">
            <span class="license-muted">
              {{ formatDateTime(record.acquiredAt) }} ~ {{ formatDateTime(record.expiresAt) }}
            </span>
          </template>
        </template>
      </a-table>
    </a-card>

    <a-modal
      v-model:open="editVisible"
      :title="editing ? '编辑 License 授权' : '新增 License 授权'"
      width="560px"
      :confirm-loading="saving"
      @ok="saveEntitlement"
    >
      <a-alert
        type="warning"
        show-icon
        class="license-edit-alert"
        message="产品码、席位、有效期由 License Key 自动解析"
        description="服务端会验签并从 Key 中读取授权信息，页面不能手工修改这些字段。"
      />
      <a-form :label-col="{ span: 6 }" :wrapper-col="{ span: 16 }" size="small">
        <a-form-item label="License Key" required>
          <a-textarea
            v-model:value="form.licenseKey"
            :rows="4"
            placeholder="粘贴 CKPLM2.… 格式的 License Key，或上传 License 文件"
            @change="previewLicense"
          />
          <div class="license-key-actions">
            <a-upload :before-upload="beforeUpload" :show-upload-list="false" accept=".lic,.txt">
              <a-button size="small"><UploadOutlined /> 上传 License 文件</a-button>
            </a-upload>
            <a-button size="small" :loading="parsing" @click="previewLicense">解析并填充</a-button>
          </div>
        </a-form-item>
        <a-form-item label="产品码">
          <a-input :value="preview?.productCode || '-'" disabled />
        </a-form-item>
        <a-form-item label="席位数">
          <a-input-number :value="preview?.seatCount ?? 0" disabled style="width:100%" />
        </a-form-item>
        <a-form-item label="状态">
          <a-input :value="preview ? 'ACTIVE' : '-'" disabled />
        </a-form-item>
        <a-form-item label="有效期">
          <a-input :value="formatRange(preview?.validFrom, preview?.validUntil)" disabled />
        </a-form-item>
        <a-form-item label="备注">
          <a-textarea v-model:value="form.note" :rows="2" placeholder="可选" />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script setup>
/**
 * 企业组织 → 授权信息。
 * 展示当前租户的网络 License 授权、席位占用与活跃会话；管理员可维护授权记录。
 */
import { computed, onMounted, reactive, ref } from 'vue'
import { message } from 'ant-design-vue'
import { PlusOutlined, ReloadOutlined, UploadOutlined } from '@ant-design/icons-vue'
import {
  getLicenseStatus, getLicenseEntitlements, getLicenseSessions,
  parseLicenseKey, saveLicenseEntitlement,
} from '@/api'

/** 概览默认汇总全部已授权产品：企业可能同时购买 CREO / Cadence / SW 等多种工具 */
const ALL_PRODUCT = 'ALL'

const productCode = ref(ALL_PRODUCT)
const loading = ref(false)
const statusData = ref(null)
const entitlements = ref([])
const sessions = ref([])

/** 产品范围选项：全部 + 授权清单里实际存在的产品码 */
const productOptions = computed(() => {
  const codes = [...new Set((entitlements.value || [])
    .map(e => e.productCode)
    .filter(Boolean))]
  return [
    { value: ALL_PRODUCT, label: '全部产品' },
    ...codes.map(code => ({ value: code, label: code })),
  ]
})

const entitlementColumns = [
  { title: '产品码', dataIndex: 'productCode', key: 'productCode', width: 160 },
  { title: 'License Key', dataIndex: 'licenseKey', key: 'licenseKey', width: 220, ellipsis: true },
  { title: '席位', dataIndex: 'seatCount', key: 'seatCount', width: 80 },
  { title: '状态', dataIndex: 'status', key: 'status', width: 100 },
  { title: '有效期', key: 'validity', width: 260 },
  { title: '备注', dataIndex: 'note', key: 'note' },
  { title: '操作', key: 'action', width: 90 },
]

const sessionColumns = [
  { title: '用户', dataIndex: 'username', key: 'username', width: 140 },
  { title: '客户端', dataIndex: 'clientId', key: 'clientId', width: 180 },
  { title: '产品码', dataIndex: 'productCode', key: 'productCode', width: 160 },
  { title: '状态', dataIndex: 'status', key: 'status', width: 100 },
  { title: '会话时间', key: 'time', width: 340 },
]

function formatDateTime(value) {
  if (!value) return '-'
  return String(value).replace('T', ' ').substring(0, 19)
}

function formatRange(from, until) {
  const a = formatDateTime(from)
  const b = formatDateTime(until)
  if (a === '-' && b === '-') return '不限'
  return `${a} ~ ${b}`
}

function licenseStatusColor(status) {
  if (status === 'ACTIVE') return 'green'
  if (status === 'EXPIRED') return 'red'
  if (status === 'DISABLED') return 'default'
  return 'blue'
}

async function loadAll() {
  loading.value = true
  const code = (productCode.value || '').trim() || ALL_PRODUCT
  productCode.value = code
  try {
    const [statusRes, entitlementRes, sessionRes] = await Promise.all([
      getLicenseStatus(code).catch(() => null),
      getLicenseEntitlements().catch(() => null),
      getLicenseSessions(code).catch(() => null),
    ])
    statusData.value = statusRes?.code === 200 ? statusRes.data : null
    entitlements.value = entitlementRes?.code === 200 ? (entitlementRes.data || []) : []
    sessions.value = sessionRes?.code === 200 ? (sessionRes.data || []) : []
  } finally {
    loading.value = false
  }
}

const editVisible = ref(false)
const saving = ref(false)
const parsing = ref(false)
const editing = ref(false)
const preview = ref(null)
const form = reactive({
  oid: null,
  licenseKey: '',
  note: '',
})

/** 服务端解析 + 验签；前端只展示解析结果，不接受手工填写授权字段。 */
async function previewLicense() {
  const key = (form.licenseKey || '').trim()
  if (!key) {
    preview.value = null
    return false
  }
  parsing.value = true
  try {
    const res = await parseLicenseKey(key)
    if (res?.code === 200) {
      preview.value = res.data || null
      return !!preview.value
    }
    preview.value = null
    message.error(res?.message || 'License Key 解析失败')
  } catch (e) {
    preview.value = null
    message.error('License Key 解析失败：' + (e?.message || '网络错误'))
  } finally {
    parsing.value = false
  }
  return false
}

/** 读取 .lic / .txt 文件内容到 Key 输入框，再交给服务端解析 */
function beforeUpload(file) {
  const reader = new FileReader()
  reader.onload = () => {
    form.licenseKey = String(reader.result || '').trim()
    previewLicense()
  }
  reader.onerror = () => message.error('License 文件读取失败')
  reader.readAsText(file)
  return false
}

function resetForm(record) {
  editing.value = !!record?.oid
  form.oid = record?.oid || null
  form.licenseKey = record?.licenseKey || ''
  form.note = record?.note || ''
  preview.value = null
  if (form.licenseKey) previewLicense()
}

function openCreate() {
  resetForm(null)
  editVisible.value = true
}

function openEdit(record) {
  resetForm(record)
  editVisible.value = true
}

async function saveEntitlement() {
  if (!(form.licenseKey || '').trim()) {
    message.warning('请导入 License Key 或 License 文件')
    return
  }
  if (!preview.value && !(await previewLicense())) return

  saving.value = true
  try {
    const res = await saveLicenseEntitlement({
      oid: form.oid || undefined,
      licenseKey: form.licenseKey.trim(),
      note: form.note,
    })
    if (res?.code === 200) {
      message.success('License 授权已保存')
      editVisible.value = false
      await loadAll()
    } else {
      message.error(res?.message || '保存 License 授权失败')
    }
  } catch (e) {
    message.error('保存 License 授权失败：' + (e?.message || '网络错误'))
  } finally {
    saving.value = false
  }
}

onMounted(loadAll)
</script>

<style scoped>
.license-page { display: flex; flex-direction: column; gap: 12px; }
.license-alert { margin-bottom: 0; }
.license-card { margin-bottom: 0; }
.license-card-title { display: flex; align-items: center; gap: 10px; }
.license-product-search { width: 280px; }
.license-stat { height: 100%; }
.license-stat-label { font-size: 12px; color: #8c8c8c; }
.license-stat-value { margin-top: 6px; font-size: 20px; font-weight: 600; color: #262626; }
.license-stat-date { font-size: 12px; font-weight: 500; line-height: 1.5; }
.license-mono { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-family: ui-monospace, SFMono-Regular, Consolas, monospace; font-size: 12px; }
.license-muted { color: #8c8c8c; font-size: 12px; }
.license-edit-alert { margin-bottom: 12px; }
.license-key-actions { display: flex; gap: 8px; margin-top: 6px; }
</style>
