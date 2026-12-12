<template>
  <!--
    原理图 Design View 在线浏览（独立页，不是弹窗）。
    入口：研发资料列表里原理图行的缩略图。
    HTML 是检入时由 Capture 导出的整份设计单文件（Portable），矢量缩放不糊；
    这里只负责定位产物 + 给足画布高度，其余交互（缩放 / 查找 / 开关层）都在 HTML 内。
  -->
  <div class="svp">
    <div class="svp-header">
      <div class="svp-left">
        <a-button type="text" size="small" @click="goBack">
          <ArrowLeftOutlined /> 返回
        </a-button>
        <span class="svp-divider" />
        <span v-if="docCode" class="svp-code">{{ docCode }}</span>
        <span class="svp-name" :title="name">{{ name }}</span>
        <a-tag v-if="versionText" color="blue">{{ versionText }}</a-tag>
        <a-tag v-if="entryUrl" color="green">Design View</a-tag>
      </div>
      <div class="svp-right">
        <a-tooltip title="在新窗口打开（便于全屏 / 截图）">
          <a-button v-if="entryUrl" size="small" @click="openBlank">
            <ExportOutlined /> 新窗口
          </a-button>
        </a-tooltip>
        <a-tooltip v-if="imageOid" title="查看检入时生成的缩略图">
          <a-button size="small" @click="openImage">
            <FileImageOutlined /> 缩略图
          </a-button>
        </a-tooltip>
      </div>
    </div>

    <div class="svp-body">
      <div v-if="loading" class="svp-state">
        <a-spin tip="正在读取设计浏览产物…" />
      </div>
      <div v-else-if="!entryUrl" class="svp-state">
        <a-empty :image="false" :description="emptyText">
          <a-button v-if="imageOid" size="small" @click="openImage">先看缩略图</a-button>
          <a-button size="small" @click="goBack">返回列表</a-button>
        </a-empty>
      </div>
      <template v-else>
        <iframe
          :src="entryUrl"
          class="svp-frame"
          frameborder="0"
          allow="fullscreen"
          @load="frameReady = true"
        />
        <div v-if="!frameReady" class="svp-frame-mask">
          <a-spin tip="正在渲染设计视图（文件较大，稍候）…" />
        </div>
      </template>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeftOutlined, ExportOutlined, FileImageOutlined } from '@ant-design/icons-vue'
import { getLatestEcadVisualization, ckFileStreamUrl } from '@/api'

const route = useRoute()
const router = useRouter()

const loading = ref(true)
const frameReady = ref(false)
/** 最近一次检入的浏览产物（EcadVisualization 视图） */
const record = ref(null)
/** 后端 404 等失败原因 */
const errorText = ref('')

const schematicOid = computed(() => String(route.params.schematicOid || ''))
const docCode = computed(() => route.query.code || '')
const name = computed(() => route.query.title || '原理图')
const versionText = computed(() => route.query.version || '')
/** 检入时生成的缩略图（PNG）：没有 HTML 产物时至少还能看图 */
const imageOid = computed(() => route.query.imageOid || '')

/** 整份设计一个文件；老产物可能只有 pages，取第一页兜底 */
const entryUrl = computed(() => {
  const r = record.value
  if (!r) return ''
  if (r.entryUrl) return r.entryUrl
  const first = r.pages?.[0]
  return first?.url || ''
})

const emptyText = computed(() =>
  errorText.value || '该原理图还没有 Design View 浏览产物，请在 Capture 中重新执行「保存检入」生成 HTML')

onMounted(async () => {
  if (!schematicOid.value) {
    loading.value = false
    errorText.value = '缺少原理图 oid，无法定位浏览产物'
    return
  }
  try {
    const res = await getLatestEcadVisualization(schematicOid.value)
    if (res?.code === 200) record.value = res.data
    else errorText.value = res?.message || ''
  } catch (e) {
    // 404 = 从未带 HTML 检入；其它错误交给拦截器提示，这里给可读文案
    errorText.value = e?.response?.data?.message || ''
  } finally {
    loading.value = false
  }
})

let maskTimer = null
/** iframe 的 load 在部分浏览器里可能不触发；超时兜底揭开遮罩，避免永久盖着 */
watch(entryUrl, (url) => {
  if (!url) return
  if (maskTimer) clearTimeout(maskTimer)
  maskTimer = setTimeout(() => { frameReady.value = true }, 15000)
})
onBeforeUnmount(() => { if (maskTimer) clearTimeout(maskTimer) })

function goBack() {
  if (window.history.length > 1) router.back()
  else router.push('/product')
}

function openBlank() {
  if (entryUrl.value) window.open(entryUrl.value, '_blank')
}

function openImage() {
  if (imageOid.value) window.open(ckFileStreamUrl(imageOid.value), '_blank')
}
</script>

<style scoped>
.svp {
  height: 100%;
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.svp-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 10px;
  margin-bottom: 10px;
  border-bottom: 1px solid #f0f0f0;
  flex-wrap: wrap;
}
.svp-left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.svp-right {
  display: flex;
  align-items: center;
  gap: 8px;
}
.svp-divider {
  width: 1px;
  height: 14px;
  background: #f0f0f0;
}
.svp-code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 13px;
  color: #1f2937;
}
.svp-name {
  font-size: 14px;
  font-weight: 600;
  color: #262626;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 42vw;
}

.svp-body {
  position: relative;
  flex: 1;
  min-height: 0;
  display: flex;
}
.svp-frame {
  flex: 1;
  min-width: 0;
  width: 100%;
  height: 100%;
  border: none;
  background: #fff;
}
/* Design View 单文件 5MB 量级：加载期间盖一层，避免用户对着白屏以为坏了 */
.svp-frame-mask {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #fff;
}
.svp-state {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 360px;
}
</style>
