<template>
  <!--
    PCB 布局图 IPC-2581 在线浏览（独立页，不是弹窗）。
    入口：PCBA 详情里「PCBA 布局图」卡片。
    轻量化文件由 Allegro 检入时同步导出并登记为 PCB_LAYOUT 迭代产物；
    这里取回 IPC-2581 XML，在浏览器里解析成板框/铜层/钻孔/器件/网络并用 Canvas 渲染。
  -->
  <div class="pvp">
    <div class="pvp-header">
      <div class="pvp-left">
        <a-button type="text" size="small" @click="goBack">
          <ArrowLeftOutlined /> 返回
        </a-button>
        <span class="pvp-divider" />
        <span v-if="docCode" class="pvp-code">{{ docCode }}</span>
        <span class="pvp-name" :title="name">{{ name }}</span>
        <a-tag v-if="versionText" color="blue">{{ versionText }}</a-tag>
        <a-tag v-if="record?.format" color="green">{{ record.format }}</a-tag>
        <a-tag v-if="model" color="cyan">在线浏览</a-tag>
        <a-tag v-else-if="pdfUrl" color="orange">PDF 预览</a-tag>
      </div>
      <div class="pvp-right">
        <a-tooltip v-if="pdfUrl" title="在新窗口打开 PDF">
          <a-button size="small" @click="openPdfBlank">
            <FilePdfOutlined /> PDF
          </a-button>
        </a-tooltip>
        <a-tooltip v-if="record?.pdfCkfileOid" title="下载 BRD PDF 预览">
          <a-button size="small" :loading="downloadingPdf" @click="downloadPdf">
            <DownloadOutlined /> 下载 PDF
          </a-button>
        </a-tooltip>
        <a-tooltip title="下载 IPC-2581 XML">
          <a-button v-if="record?.ckfileOid" size="small" :loading="downloading" @click="downloadFile">
            <DownloadOutlined /> 下载
          </a-button>
        </a-tooltip>
      </div>
    </div>

    <div class="pvp-body">
      <div v-if="busy" class="pvp-state">
        <a-spin :tip="busyText" />
      </div>
      <PcbViewer v-else-if="model" :model="model" />
      <iframe v-else-if="pdfUrl" :src="pdfUrl" class="pvp-pdf" frameborder="0" />
      <div v-else class="pvp-state">
        <a-empty :image="false" :description="emptyText">
          <a-space>
            <a-button v-if="record?.ckfileOid" size="small" @click="reload">重新加载</a-button>
            <a-button size="small" @click="goBack">返回</a-button>
          </a-space>
        </a-empty>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, markRaw, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeftOutlined, DownloadOutlined, FilePdfOutlined } from '@ant-design/icons-vue'
import { message } from 'ant-design-vue'
import { getLatestPcbVisualization } from '@/api'
import { parseIpc2581 } from '@/utils/ipc2581'
import PcbViewer from '@/components/pcb/PcbViewer.vue'

const route = useRoute()
const router = useRouter()

const loading = ref(true)
const fileLoading = ref(false)
const parsing = ref(false)
const downloading = ref(false)
const downloadingPdf = ref(false)
const record = ref(null)
const model = shallowRef(null)
const errorText = ref('')
const busyText = ref('正在读取 IPC-2581 轻量化文件…')

const engDocumentOid = computed(() => String(route.params.engDocumentOid || ''))
const docCode = computed(() => route.query.code || '')
const name = computed(() => route.query.title || 'PCB 布局图')
const versionText = computed(() => route.query.version || '')
const pdfUrl = computed(() => record.value?.pdfUrl || '')
const busy = computed(() => loading.value || fileLoading.value || parsing.value)

const emptyText = computed(() =>
  errorText.value || '该 PCB 布局图还没有 IPC-2581 轻量化文件，请在 Allegro 中重新检入生成')

let loadSeq = 0

async function fetchIpc2581Text(url) {
  const token = localStorage.getItem('token') || ''
  const resp = await fetch(url, {
    headers: token ? { Authorization: `Bearer ${token}` } : {},
  })
  if (!resp.ok) {
    throw new Error(`读取 IPC-2581 文件失败（HTTP ${resp.status}）`)
  }
  return resp.text()
}

async function load() {
  const seq = ++loadSeq
  model.value = null
  record.value = null
  errorText.value = ''
  loading.value = true
  fileLoading.value = false
  parsing.value = false
  busyText.value = '正在读取 IPC-2581 轻量化文件…'

  if (!engDocumentOid.value) {
    loading.value = false
    errorText.value = '缺少 PCB 布局图 oid，无法定位轻量化文件'
    return
  }

  try {
    const res = await getLatestPcbVisualization(engDocumentOid.value)
    if (seq !== loadSeq) return
    if (res?.code !== 200 || !res.data) {
      errorText.value = res?.message || ''
      return
    }
    record.value = res.data

    if (!record.value.url) {
      if (record.value.pdfUrl) return // 只有 PDF 时交给模板里的 PDF 预览兜底
      errorText.value = '轻量化记录没有可读取的文件地址'
      return
    }

    loading.value = false
    fileLoading.value = true
    busyText.value = '正在下载 IPC-2581 文件…'
    const xmlText = await fetchIpc2581Text(record.value.url)
    if (seq !== loadSeq) return

    fileLoading.value = false
    parsing.value = true
    busyText.value = '正在解析板框、图层与器件…'
    // 让浏览器先画出解析中的提示，再执行同步解析
    await new Promise((resolve) => setTimeout(resolve, 20))
    if (seq !== loadSeq) return
    const parsed = parseIpc2581(xmlText)
    if (seq !== loadSeq) return
    model.value = markRaw(parsed)
  } catch (e) {
    if (seq !== loadSeq) return
    // 有 PDF 时，IPC-2581 读取/解析失败不堵死页面，退回 PDF 预览
    if (!record.value?.pdfUrl) {
      errorText.value = e?.response?.data?.message || e?.message || 'IPC-2581 文件解析失败'
    }
  } finally {
    if (seq === loadSeq) {
      loading.value = false
      fileLoading.value = false
      parsing.value = false
    }
  }
}

function reload() {
  load()
}

watch(engDocumentOid, () => { load() }, { immediate: true })

function goBack() {
  if (window.history.length > 1) router.back()
  else router.push('/product')
}

function openPdfBlank() {
  if (pdfUrl.value) window.open(pdfUrl.value, '_blank')
}

async function downloadPdf() {
  const oid = record.value?.pdfCkfileOid
  if (!oid) return
  downloadingPdf.value = true
  try {
    const token = localStorage.getItem('token') || ''
    const resp = await fetch(`/api/ckfiles/${oid}/download`, {
      headers: token ? { Authorization: `Bearer ${token}` } : {}
    })
    if (!resp.ok) throw new Error('HTTP ' + resp.status)
    const blob = await resp.blob()
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `${name.value || 'layout'}.pdf`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
  } catch (e) {
    message.error('下载 PDF 失败')
  } finally {
    downloadingPdf.value = false
  }
}

async function downloadFile() {
  const oid = record.value?.ckfileOid
  if (!oid) return
  downloading.value = true
  try {
    const token = localStorage.getItem('token') || ''
    const resp = await fetch(`/api/ckfiles/${oid}/download`, {
      headers: token ? { Authorization: `Bearer ${token}` } : {}
    })
    if (!resp.ok) throw new Error('HTTP ' + resp.status)
    const blob = await resp.blob()
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = record.value?.fileName || 'layout_ipc2581.xml'
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
  } catch (e) {
    message.error('下载 IPC-2581 失败')
  } finally {
    downloading.value = false
  }
}

onBeforeUnmount(() => { loadSeq += 1 })
</script>

<style scoped>
.pvp {
  height: 100%;
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.pvp-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 10px;
  margin-bottom: 10px;
  border-bottom: 1px solid #f0f0f0;
  flex-wrap: wrap;
}
.pvp-left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.pvp-right {
  display: flex;
  align-items: center;
  gap: 8px;
}
.pvp-divider {
  width: 1px;
  height: 14px;
  background: #f0f0f0;
}
.pvp-code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 13px;
  color: #1f2937;
}
.pvp-name {
  font-size: 14px;
  font-weight: 600;
  color: #262626;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 42vw;
}
.pvp-body {
  position: relative;
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
}
.pvp-state {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 360px;
}
.pvp-pdf {
  flex: 1;
  width: 100%;
  min-height: 0;
  border: 1px solid #eef0f3;
  border-radius: 8px;
  background: #fff;
}
</style>
