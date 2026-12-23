<template>
  <div class="pv">
    <aside class="pv-side">
      <a-tabs v-model:activeKey="sideTab" size="small" class="pv-tabs">
        <a-tab-pane key="layers" :tab="`图层 (${model.layers.length})`">
          <div class="pv-quick">
            <a-button size="small" @click="showAllLayers">全部显示</a-button>
            <a-button size="small" @click="showSide('TOP')">仅顶层</a-button>
            <a-button size="small" @click="showSide('BOTTOM')">仅底层</a-button>
          </div>
          <div class="pv-checks">
            <a-checkbox v-model:checked="showComponents">器件外框</a-checkbox>
            <a-checkbox v-model:checked="labelsVisible">位号</a-checkbox>
          </div>
          <div class="pv-list">
            <div
              v-for="layer in model.layers"
              :key="layer.name"
              class="pv-layer-row"
              :class="{ 'is-off': !visibleLayers[layer.name] }"
              @click="toggleLayer(layer.name)"
            >
              <a-checkbox
                :checked="visibleLayers[layer.name]"
                @click.stop
                @change="(e) => setLayer(layer.name, e.target.checked)"
              />
              <span class="pv-color-dot" :style="{ background: layer.color }" />
              <span class="pv-layer-name" :title="layer.name">{{ layer.name }}</span>
              <span class="pv-layer-fn">{{ layer.function || layer.side }}</span>
              <span class="pv-layer-count">{{ layer.primitives.length }}</span>
            </div>
            <div v-if="!model.layers.length" class="pv-empty">没有可显示的图层图元</div>
          </div>
        </a-tab-pane>

        <a-tab-pane key="components" :tab="`器件 (${model.components.length})`">
          <a-input v-model:value="compSearch" size="small" allow-clear placeholder="搜索位号 / 型号 / 封装">
            <template #prefix><SearchOutlined /></template>
          </a-input>
          <div class="pv-list pv-list--items">
            <button
              v-for="comp in filteredComponents"
              :key="comp.refDes"
              type="button"
              class="pv-item"
              :class="{ 'is-active': activeComp === comp.refDes }"
              @click="selectComponent(comp.refDes)"
              @mouseenter="hoverFromList(comp)"
              @mouseleave="clearHoverFromList"
            >
              <span class="pv-item-main">{{ comp.refDes }}</span>
              <span class="pv-item-sub">{{ comp.part || comp.packageRef || '-' }}</span>
            </button>
            <div v-if="!filteredComponents.length" class="pv-empty">无匹配器件</div>
          </div>
        </a-tab-pane>

        <a-tab-pane key="nets" :tab="`网络 (${model.nets.length})`">
          <a-input v-model:value="netSearch" size="small" allow-clear placeholder="搜索网络名">
            <template #prefix><SearchOutlined /></template>
          </a-input>
          <div class="pv-list pv-list--items">
            <button
              v-for="net in filteredNets"
              :key="net.name"
              type="button"
              class="pv-item"
              :class="{ 'is-active': activeNet === net.name }"
              @click="selectNet(net.name)"
            >
              <span class="pv-item-main pv-item-main--net" :title="net.name">{{ net.name }}</span>
              <span class="pv-item-sub">{{ net.pinCount ? `${net.pinCount} 引脚` : '' }}</span>
            </button>
            <div v-if="!filteredNets.length" class="pv-empty">无匹配网络</div>
          </div>
        </a-tab-pane>
      </a-tabs>
    </aside>

    <section ref="stageRef" class="pv-stage">
      <canvas
        ref="canvasRef"
        class="pv-canvas"
        :class="{ 'is-dragging': isDragging }"
        @wheel.prevent="onWheel"
        @pointerdown="onPointerDown"
        @pointermove="onPointerMove"
        @pointerup="onPointerUp"
        @pointercancel="onPointerUp"
        @pointerleave="onPointerLeave"
      />

      <div class="pv-tools">
        <a-tooltip title="放大">
          <a-button size="small" @click="zoomBy(1.25)"><ZoomInOutlined /></a-button>
        </a-tooltip>
        <a-tooltip title="缩小">
          <a-button size="small" @click="zoomBy(0.8)"><ZoomOutOutlined /></a-button>
        </a-tooltip>
        <a-tooltip title="适应窗口（双击画布也可）">
          <a-button size="small" @click="fitView"><ExpandOutlined /> 适应窗口</a-button>
        </a-tooltip>
      </div>

      <div v-if="activeNet || activeComp" class="pv-active-chip">
        <span class="pv-active-label">{{ activeNet ? '高亮网络' : '高亮器件' }}</span>
        <span class="pv-active-value">{{ activeNet || activeComp }}</span>
        <a-button type="text" size="small" class="pv-active-clear" @click="clearSelection">
          <CloseOutlined />
        </a-button>
      </div>

      <div v-if="hoverComp && !isDragging" class="pv-tooltip" :style="tooltipStyle">
        <strong>{{ hoverComp.refDes }}</strong>
        <span v-if="hoverComp.part">{{ hoverComp.part }}</span>
        <span v-if="hoverComp.packageRef" class="pv-tooltip-sub">{{ hoverComp.packageRef }}</span>
      </div>

      <div class="pv-foot">
        <span>板框 {{ formatDim(boardSize.widthMm) }} × {{ formatDim(boardSize.heightMm) }} mm</span>
        <span>图层 {{ model.stats.layerCount }}</span>
        <span>器件 {{ model.stats.componentCount }}</span>
        <span>网络 {{ model.stats.netCount }}</span>
        <span>钻孔 {{ model.stats.drillCount }}</span>
        <span>图元 {{ model.stats.primitiveCount }}</span>
        <span v-if="skippedText" class="pv-skipped" :title="skippedText">未渲染：{{ skippedText }}</span>
      </div>
    </section>
  </div>
</template>

<script setup>
/**
 * IPC-2581 布板图查看器（Canvas 2D）。
 *
 * <p>数据来自 `@/utils/ipc2581.js` 的解析结果。渲染分三层：
 * 板框背景 → 铜层/钻孔层（走线、铜皮、焊盘、孔）→ 器件外框与位号。
 * 交互：滚轮缩放、拖拽平移、双击适应窗口、图层显隐、器件/网络高亮。
 *
 * <p>为什么用 Canvas 而不是 SVG：一块真实布板动辄几万段走线/焊盘，
 * 逐个建 SVG 节点会直接把页面拖死；Canvas 按线宽合并路径后绘制，稳得多。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import {
  CloseOutlined,
  ExpandOutlined,
  SearchOutlined,
  ZoomInOutlined,
  ZoomOutOutlined,
} from '@ant-design/icons-vue'

const props = defineProps({
  /** parseIpc2581() 的返回值（页面侧已 markRaw） */
  model: { type: Object, required: true },
})

const sideTab = ref('layers')
const compSearch = ref('')
const netSearch = ref('')
const labelsVisible = ref(true)
const showComponents = ref(true)
const visibleLayers = reactive({})
const activeNet = ref('')
const activeComp = ref('')
const isDragging = ref(false)
const hoverComp = ref(null)
const hoverPos = reactive({ x: 0, y: 0 })

const stageRef = ref(null)
const canvasRef = ref(null)

const filteredComponents = computed(() => {
  const kw = compSearch.value.trim().toLowerCase()
  const list = props.model.components || []
  if (!kw) return list
  return list.filter((c) =>
    String(c.refDes || '').toLowerCase().includes(kw)
    || String(c.part || '').toLowerCase().includes(kw)
    || String(c.packageRef || '').toLowerCase().includes(kw))
})

const filteredNets = computed(() => {
  const kw = netSearch.value.trim().toLowerCase()
  const list = props.model.nets || []
  if (!kw) return list
  return list.filter((n) => String(n.name || '').toLowerCase().includes(kw))
})

const boardSize = computed(() => props.model?.boardBounds || props.model?.bounds || {})

const skippedText = computed(() => {
  const skipped = props.model?.stats?.skipped || {}
  const entries = Object.entries(skipped)
  if (!entries.length) return ''
  return entries.slice(0, 4).map(([k, v]) => `${k}×${v}`).join('、')
    + (entries.length > 4 ? ` 等 ${entries.length} 类` : '')
})

const tooltipStyle = computed(() => ({
  left: `${hoverPos.x + 14}px`,
  top: `${hoverPos.y + 14}px`,
}))

// ==================== 变换状态 ====================

let ctx = null
let canvasW = 0
let canvasH = 0
let dpr = 1
let fitScale = 1
let everFitted = false
let rafId = 0
const transform = reactive({ scale: 1, tx: 0, ty: 0 })
let dragState = null

function formatDim(v) {
  const n = Number(v)
  if (!Number.isFinite(n)) return '-'
  return n >= 100 ? n.toFixed(1) : n.toFixed(2)
}

// ==================== 图层与选择 ====================

function resetLayerVisibility() {
  for (const key of Object.keys(visibleLayers)) delete visibleLayers[key]
  for (const layer of props.model.layers || []) visibleLayers[layer.name] = true
}

function setLayer(name, visible) {
  visibleLayers[name] = visible
  scheduleDraw()
}

function toggleLayer(name) {
  setLayer(name, !visibleLayers[name])
}

function showAllLayers() {
  for (const layer of props.model.layers || []) visibleLayers[layer.name] = true
  scheduleDraw()
}

function showSide(side) {
  for (const layer of props.model.layers || []) {
    const fn = String(layer.function || '').toUpperCase()
    const name = String(layer.name || '').toUpperCase()
    const isDrill = fn === 'DRILL' || name.includes('DRILL')
    const isTop = layer.side === 'TOP' || name === 'TOP' || name.endsWith('_TOP')
    const isBottom = layer.side === 'BOTTOM' || name === 'BOTTOM' || name.endsWith('_BOTTOM')
    visibleLayers[layer.name] = !isDrill && (side === 'TOP' ? isTop : isBottom)
  }
  scheduleDraw()
}

function selectComponent(refDes) {
  activeNet.value = ''
  activeComp.value = activeComp.value === refDes ? '' : refDes
}

function selectNet(name) {
  activeComp.value = ''
  activeNet.value = activeNet.value === name ? '' : name
}

function clearSelection() {
  activeNet.value = ''
  activeComp.value = ''
}

function hoverFromList(comp) {
  hoverComp.value = comp
}
function clearHoverFromList() {
  hoverComp.value = null
}

// ==================== 绘制 ====================

function scheduleDraw() {
  if (rafId) return
  rafId = requestAnimationFrame(() => {
    rafId = 0
    draw()
  })
}

function worldToScreen(x, y) {
  return [x * transform.scale + transform.tx, -y * transform.scale + transform.ty]
}

function screenToWorld(sx, sy) {
  return [
    (sx - transform.tx) / transform.scale,
    (transform.ty - sy) / transform.scale,
  ]
}

function resizeCanvas() {
  const stage = stageRef.value
  const canvas = canvasRef.value
  if (!stage || !canvas) return
  const rect = stage.getBoundingClientRect()
  const w = Math.max(1, Math.floor(rect.width))
  const h = Math.max(1, Math.floor(rect.height))
  const nextDpr = Math.min(window.devicePixelRatio || 1, 2)
  const oldW = canvasW
  const oldH = canvasH
  if (canvas.width !== Math.floor(w * nextDpr) || canvas.height !== Math.floor(h * nextDpr)) {
    canvas.width = Math.floor(w * nextDpr)
    canvas.height = Math.floor(h * nextDpr)
    canvas.style.width = `${w}px`
    canvas.style.height = `${h}px`
  }
  canvasW = w
  canvasH = h
  dpr = nextDpr
  ctx = canvas.getContext('2d')
  if (!everFitted) {
    fitView()
  } else if (oldW && oldH && (oldW !== w || oldH !== h)) {
    // 侧栏/窗口尺寸变化时保持视图中心不动
    transform.tx += (w - oldW) / 2
    transform.ty += (h - oldH) / 2
    scheduleDraw()
  } else {
    scheduleDraw()
  }
}

function fitView() {
  if (!canvasW || !canvasH || !props.model) return
  const b = props.model.bounds
  const pad = 40
  const sx = (canvasW - pad * 2) / Math.max(b.width, 1e-9)
  const sy = (canvasH - pad * 2) / Math.max(b.height, 1e-9)
  const scale = Math.max(0.00001, Math.min(sx, sy))
  transform.scale = scale
  transform.tx = canvasW / 2 - ((b.minX + b.maxX) / 2) * scale
  transform.ty = canvasH / 2 + ((b.minY + b.maxY) / 2) * scale
  fitScale = scale
  everFitted = true
  scheduleDraw()
}

function zoomBy(factor) {
  if (!canvasW || !canvasH) return
  const mx = canvasW / 2
  const my = canvasH / 2
  zoomAt(mx, my, factor)
}

function zoomAt(mx, my, factor) {
  const oldScale = transform.scale
  const [wx, wy] = screenToWorld(mx, my)
  const minScale = Math.max(1e-5, fitScale / 80)
  const maxScale = Math.max(fitScale * 600, 1)
  const next = Math.min(maxScale, Math.max(minScale, oldScale * factor))
  transform.scale = next
  transform.tx = mx - wx * next
  transform.ty = my + wy * next
  scheduleDraw()
}

function layerDrawRank(layer) {
  const fn = String(layer.function || '').toUpperCase()
  const name = String(layer.name || '').toUpperCase()
  if (fn === 'DRILL' || name.includes('DRILL')) return 40
  if (layer.side === 'BOTTOM' || name === 'BOTTOM' || name.endsWith('_BOTTOM')) return 10
  if (layer.side === 'TOP' || name === 'TOP' || name.endsWith('_TOP') || fn === 'CONDUCTOR') return 30
  return 20
}

function draw() {
  if (!ctx) return
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
  ctx.clearRect(0, 0, canvasW, canvasH)
  ctx.fillStyle = '#ffffff'
  ctx.fillRect(0, 0, canvasW, canvasH)

  const model = props.model
  const scale = transform.scale
  const tx = transform.tx
  const ty = transform.ty
  const active = activeNet.value || activeComp.value
  const hlColor = activeNet.value ? '#ff7a00' : '#7c3aed'

  drawBoard(scale, tx, ty)

  // 先画底层/内层，再画顶层，最后画钻孔
  const layers = [...model.layers].sort((a, b) => layerDrawRank(a) - layerDrawRank(b))
  for (const layer of layers) {
    if (!visibleLayers[layer.name]) continue
    drawLayer(layer, scale, tx, ty, active, hlColor)
  }

  if (showComponents.value) drawComponents(scale, tx, ty, active)
}

function drawBoard(scale, tx, ty) {
  const model = props.model
  const paths = model.profile || []
  ctx.save()
  if (paths.length) {
    ctx.beginPath()
    for (const ring of paths) {
      ring.forEach(([x, y], i) => {
        const sx = x * scale + tx
        const sy = -y * scale + ty
        if (i === 0) ctx.moveTo(sx, sy)
        else ctx.lineTo(sx, sy)
      })
      ctx.closePath()
    }
    ctx.fillStyle = '#f7faf8'
    ctx.fill('evenodd')
    ctx.strokeStyle = '#94a3b8'
    ctx.lineWidth = 1.25
    ctx.stroke()
  } else {
    const b = model.bounds
    const [x0, y0] = worldToScreen(b.minX, b.maxY)
    const [x1, y1] = worldToScreen(b.maxX, b.minY)
    ctx.fillStyle = '#f7faf8'
    ctx.fillRect(x0, y0, x1 - x0, y1 - y0)
    ctx.strokeStyle = '#94a3b8'
    ctx.lineWidth = 1.25
    ctx.strokeRect(x0, y0, x1 - x0, y1 - y0)
  }
  ctx.restore()
}

function drawLayer(layer, scale, tx, ty, active, hlColor) {
  const baseColor = layer.color || '#64748b'
  const lineGroups = new Map()

  for (const prim of layer.primitives) {
    const matched = !active
      || (activeNet.value && prim.net === activeNet.value)
      || (activeComp.value && prim.comp === activeComp.value)
    const alpha = matched ? 1 : 0.1
    const color = active && matched ? hlColor : baseColor

    if (prim.kind === 'line') {
      const width = Math.max(0.75, (prim.width || 0) * scale)
      const key = `${width.toFixed(2)}|${color}|${alpha}`
      let group = lineGroups.get(key)
      if (!group) {
        group = { path: new Path2D(), width, color, alpha }
        lineGroups.set(key, group)
      }
      const path = group.path
      prim.pts.forEach(([x, y], i) => {
        const sx = x * scale + tx
        const sy = -y * scale + ty
        if (i === 0) path.moveTo(sx, sy)
        else path.lineTo(sx, sy)
      })
      continue
    }

    if (prim.kind === 'poly') {
      if (!prim.pts || prim.pts.length < 3) continue
      ctx.save()
      ctx.globalAlpha = alpha
      ctx.fillStyle = color
      ctx.beginPath()
      prim.pts.forEach(([x, y], i) => {
        const sx = x * scale + tx
        const sy = -y * scale + ty
        if (i === 0) ctx.moveTo(sx, sy)
        else ctx.lineTo(sx, sy)
      })
      ctx.closePath()
      ctx.fill()
      ctx.restore()
      continue
    }

    if (prim.kind === 'circle') {
      const sx = prim.cx * scale + tx
      const sy = -prim.cy * scale + ty
      const r = Math.max(prim.isHole ? 0.9 : 0.6, prim.r * scale)
      ctx.save()
      ctx.globalAlpha = alpha
      ctx.fillStyle = prim.isHole ? (active && matched ? hlColor : '#3f4a5a') : color
      if (prim.isHole) {
        ctx.beginPath()
        ctx.arc(sx, sy, r, 0, Math.PI * 2)
        ctx.fill()
        ctx.strokeStyle = 'rgba(255,255,255,0.9)'
        ctx.lineWidth = Math.max(0.6, Math.min(1.2, r * 0.25))
        ctx.stroke()
      } else {
        ctx.beginPath()
        ctx.arc(sx, sy, r, 0, Math.PI * 2)
        ctx.fill()
      }
      ctx.restore()
    }
  }

  for (const group of lineGroups.values()) {
    ctx.save()
    ctx.globalAlpha = group.alpha
    ctx.strokeStyle = group.color
    ctx.lineWidth = group.width
    ctx.lineCap = 'round'
    ctx.lineJoin = 'round'
    ctx.stroke(group.path)
    ctx.restore()
  }
}

function drawComponents(scale, tx, ty, active) {
  const model = props.model
  if (!model.components?.length) return
  const scaleRatio = fitScale > 0 ? scale / fitScale : 1
  const showAllLabels = labelsVisible.value
    && (model.components.length <= 120 || scaleRatio >= 1.35)
  const hoverDes = hoverComp.value?.refDes || ''

  for (const comp of model.components) {
    const selected = activeComp.value === comp.refDes
    const isHover = hoverDes === comp.refDes
    // 网络高亮时器件外框退到背景；选中器件时只保留选中件
    let alpha = 1
    if (activeNet.value) alpha = 0.18
    else if (activeComp.value && !selected) alpha = 0.15

    if (comp.outlines?.length) {
      ctx.save()
      ctx.globalAlpha = alpha
      ctx.beginPath()
      for (const ring of comp.outlines) {
        ring.forEach(([x, y], i) => {
          const sx = x * scale + tx
          const sy = -y * scale + ty
          if (i === 0) ctx.moveTo(sx, sy)
          else ctx.lineTo(sx, sy)
        })
        ctx.closePath()
      }
      if (selected) {
        ctx.fillStyle = 'rgba(124, 58, 237, 0.1)'
        ctx.fill()
        ctx.strokeStyle = '#7c3aed'
        ctx.lineWidth = 2
      } else if (isHover) {
        ctx.strokeStyle = '#0ea5e9'
        ctx.lineWidth = 1.6
      } else {
        ctx.strokeStyle = '#7c8799'
        ctx.lineWidth = 1
      }
      ctx.stroke()
      ctx.restore()
    }

    if (showAllLabels || selected || isHover) {
      const cx = (comp.bbox.minX + comp.bbox.maxX) / 2
      const cy = (comp.bbox.minY + comp.bbox.maxY) / 2
      const [sx, sy] = worldToScreen(cx, cy)
      if (sx < -60 || sy < -20 || sx > canvasW + 60 || sy > canvasH + 20) continue
      ctx.save()
      ctx.globalAlpha = selected || isHover ? 1 : (active ? 0.55 : 0.85)
      ctx.font = `${selected || isHover ? '600 ' : ''}10px ui-monospace, SFMono-Regular, Menlo, Consolas, monospace`
      ctx.textAlign = 'center'
      ctx.textBaseline = 'middle'
      ctx.lineWidth = 3
      ctx.strokeStyle = 'rgba(255,255,255,0.92)'
      ctx.strokeText(comp.refDes, sx, sy)
      ctx.fillStyle = selected ? '#5b21b6' : (isHover ? '#0369a1' : '#334155')
      ctx.fillText(comp.refDes, sx, sy)
      ctx.restore()
    }
  }
}

// ==================== 交互 ====================

function findComponentAt(wx, wy) {
  const comps = props.model.components || []
  if (!comps.length) return null
  const pad = 4 / Math.max(transform.scale, 1e-6)
  let found = null
  let bestArea = Infinity
  for (const comp of comps) {
    const b = comp.bbox
    if (!b) continue
    if (wx >= b.minX - pad && wx <= b.maxX + pad && wy >= b.minY - pad && wy <= b.maxY + pad) {
      const area = Math.max(1e-12, (b.maxX - b.minX) * (b.maxY - b.minY))
      if (area < bestArea) {
        bestArea = area
        found = comp
      }
    }
  }
  return found
}

function eventPos(e) {
  const rect = canvasRef.value.getBoundingClientRect()
  return { x: e.clientX - rect.left, y: e.clientY - rect.top }
}

function onPointerDown(e) {
  if (e.pointerType === 'mouse' && e.button !== 0) return
  const pos = eventPos(e)
  dragState = {
    startX: pos.x,
    startY: pos.y,
    lastX: pos.x,
    lastY: pos.y,
    moved: false,
    pointerId: e.pointerId,
  }
  isDragging.value = true
  hoverComp.value = null
  try {
    canvasRef.value.setPointerCapture(e.pointerId)
  } catch (err) {
    // 某些浏览器在 pointerdown 后立刻释放时会抛错，忽略即可
  }
}

function onPointerMove(e) {
  const pos = eventPos(e)
  if (dragState) {
    const dx = pos.x - dragState.lastX
    const dy = pos.y - dragState.lastY
    if (Math.abs(pos.x - dragState.startX) > 3 || Math.abs(pos.y - dragState.startY) > 3) {
      dragState.moved = true
    }
    if (dragState.moved) {
      transform.tx += dx
      transform.ty += dy
      scheduleDraw()
    }
    dragState.lastX = pos.x
    dragState.lastY = pos.y
    return
  }
  const [wx, wy] = screenToWorld(pos.x, pos.y)
  const hit = findComponentAt(wx, wy)
  if (hit) {
    hoverComp.value = hit
    hoverPos.x = pos.x
    hoverPos.y = pos.y
  } else {
    hoverComp.value = null
  }
}

function onPointerUp(e) {
  if (!dragState) return
  const state = dragState
  const pos = eventPos(e)
  dragState = null
  isDragging.value = false
  try {
    canvasRef.value.releasePointerCapture(state.pointerId)
  } catch (err) {
    // ignore
  }
  if (state.moved) return
  // 单击：命中器件则选中/取消，否则清空高亮
  const [wx, wy] = screenToWorld(pos.x, pos.y)
  const hit = findComponentAt(wx, wy)
  if (hit) {
    selectComponent(hit.refDes)
  } else if (activeNet.value || activeComp.value) {
    clearSelection()
  }
}

function onPointerLeave() {
  if (!dragState) hoverComp.value = null
}

function onWheel(e) {
  const pos = eventPos(e)
  const factor = Math.exp(-e.deltaY * 0.0015)
  zoomAt(pos.x, pos.y, factor)
}

function onDoubleClick() {
  fitView()
}

// ==================== 生命周期 ====================

let resizeObserver = null

function initFromModel() {
  resetLayerVisibility()
  activeNet.value = ''
  activeComp.value = ''
  hoverComp.value = null
  compSearch.value = ''
  netSearch.value = ''
  everFitted = false
  nextTick(() => {
    resizeCanvas()
    fitView()
  })
}

watch(() => props.model, initFromModel, { immediate: true })
watch([activeNet, activeComp, labelsVisible, showComponents], () => scheduleDraw())

onMounted(() => {
  if (typeof ResizeObserver !== 'undefined' && stageRef.value) {
    resizeObserver = new ResizeObserver(() => resizeCanvas())
    resizeObserver.observe(stageRef.value)
  }
  canvasRef.value?.addEventListener('dblclick', onDoubleClick)
  resizeCanvas()
  if (!everFitted) fitView()
})

onBeforeUnmount(() => {
  if (rafId) cancelAnimationFrame(rafId)
  if (resizeObserver) resizeObserver.disconnect()
  canvasRef.value?.removeEventListener('dblclick', onDoubleClick)
})
</script>

<style scoped>
.pv {
  display: flex;
  flex: 1;
  min-width: 0;
  min-height: 0;
  gap: 10px;
}
.pv-side {
  width: 258px;
  flex-shrink: 0;
  border: 1px solid #eef0f3;
  border-radius: 8px;
  background: #fff;
  display: flex;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
}
.pv-tabs {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
}
.pv-tabs :deep(.ant-tabs-nav) {
  margin: 0;
  padding: 0 10px;
}
.pv-tabs :deep(.ant-tabs-content-holder) {
  flex: 1;
  min-height: 0;
  overflow: hidden;
}
.pv-tabs :deep(.ant-tabs-content) {
  height: 100%;
}
.pv-tabs :deep(.ant-tabs-tabpane) {
  height: 100%;
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.pv-quick {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  padding: 10px 10px 0;
}
.pv-checks {
  display: flex;
  gap: 12px;
  padding: 10px 10px 6px;
  font-size: 12px;
}
.pv-list {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 6px 8px 10px;
}
.pv-list--items {
  padding-top: 8px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.pv-side :deep(.ant-input-affix-wrapper) {
  margin: 8px 10px 0;
  width: calc(100% - 20px);
  flex-shrink: 0;
}
.pv-layer-row {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 6px 8px;
  border-radius: 5px;
  cursor: pointer;
  font-size: 12px;
  color: #374151;
}
.pv-layer-row:hover {
  background: #f6f8fa;
}
.pv-layer-row.is-off {
  color: #b1b8c2;
}
.pv-layer-row.is-off .pv-layer-name {
  text-decoration: line-through;
}
.pv-color-dot {
  width: 10px;
  height: 10px;
  border-radius: 2px;
  flex-shrink: 0;
  border: 1px solid rgba(0, 0, 0, 0.08);
}
.pv-layer-name {
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 110px;
}
.pv-layer-fn {
  font-size: 10px;
  color: #9aa3af;
  text-transform: uppercase;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pv-layer-count {
  margin-left: auto;
  font-size: 11px;
  color: #9aa3af;
  font-variant-numeric: tabular-nums;
}
.pv-item {
  display: flex;
  align-items: baseline;
  gap: 8px;
  width: 100%;
  border: none;
  background: transparent;
  text-align: left;
  padding: 6px 8px;
  border-radius: 5px;
  cursor: pointer;
  font-size: 12px;
  color: #374151;
}
.pv-item:hover {
  background: #f6f8fa;
}
.pv-item.is-active {
  background: #eef7ff;
  color: #0b6bcb;
}
.pv-item-main {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-weight: 600;
  flex-shrink: 0;
}
.pv-item-main--net {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pv-item-sub {
  margin-left: auto;
  font-size: 11px;
  color: #9aa3af;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pv-empty {
  padding: 24px 8px;
  text-align: center;
  font-size: 12px;
  color: #9aa3af;
}
.pv-stage {
  position: relative;
  flex: 1;
  min-width: 0;
  min-height: 0;
  border: 1px solid #eef0f3;
  border-radius: 8px;
  background: #fff;
  overflow: hidden;
}
.pv-canvas {
  /* 必须绝对定位脱离文档流：canvas.width 由 ResizeObserver 按 stage 尺寸回写，
     若留在流内会把 stage 的 min-content 撑大，形成「越撑越大 + 每帧清空」的死循环 */
  position: absolute;
  inset: 0;
  display: block;
  width: 100%;
  height: 100%;
  cursor: grab;
  touch-action: none;
}
.pv-canvas.is-dragging {
  cursor: grabbing;
}
.pv-tools {
  position: absolute;
  top: 10px;
  right: 10px;
  display: flex;
  gap: 6px;
  background: rgba(255, 255, 255, 0.92);
  padding: 4px;
  border: 1px solid #eef0f3;
  border-radius: 6px;
  box-shadow: 0 1px 4px rgba(15, 23, 42, 0.06);
}
.pv-active-chip {
  position: absolute;
  top: 10px;
  left: 10px;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 4px 6px 4px 10px;
  background: rgba(255, 255, 255, 0.95);
  border: 1px solid #ffd591;
  border-radius: 6px;
  font-size: 12px;
  box-shadow: 0 1px 4px rgba(15, 23, 42, 0.06);
  max-width: 55%;
}
.pv-active-label {
  color: #9a6700;
}
.pv-active-value {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-weight: 600;
  color: #7c3aed;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pv-active-clear {
  padding: 0 4px;
  height: 20px;
  min-width: 20px;
}
.pv-tooltip {
  position: absolute;
  z-index: 3;
  pointer-events: none;
  background: rgba(17, 24, 39, 0.92);
  color: #fff;
  padding: 5px 8px;
  border-radius: 5px;
  font-size: 11px;
  display: flex;
  flex-direction: column;
  gap: 1px;
  max-width: 260px;
  white-space: nowrap;
}
.pv-tooltip-sub {
  color: #cbd5e1;
  font-size: 10px;
}
.pv-foot {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  padding: 6px 12px;
  font-size: 11px;
  color: #64748b;
  background: rgba(255, 255, 255, 0.92);
  border-top: 1px solid #f0f2f5;
  pointer-events: none;
}
.pv-skipped {
  margin-left: auto;
  color: #b45309;
}
</style>
