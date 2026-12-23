<template>
  <div class="emt">
    <div class="emt-header">
      <span class="emt-title">装配结构</span>
      <span class="emt-count">{{ totalCount }} 项</span>
    </div>

    <a-input
      v-model:value="keyword"
      size="small"
      placeholder="搜索编码 / CAD 名称 / 文件名 / 版本"
      allow-clear
      class="emt-search"
    />

    <div class="emt-tree">
      <a-table
        v-if="treeData.length"
        :columns="columns"
        :data-source="treeData"
        :pagination="false"
        :expanded-row-keys="expandedKeys"
        :indent-size="0"
        row-key="key"
        size="small"
        children-column-name="children"
        :locale="{ emptyText: '暂无装配成员数据' }"
      >
        <!-- 展开箭头自绘：antd 默认图标固定在最左侧，和"按层级缩进的虚线"排不到一条线上 -->
        <template #expandIcon><span class="emt-noop" /></template>
        <template #bodyCell="{ column, record }">
          <!-- 树列：缩进虚线 + 展开箭头 + 缩略图 + CAD 名称（只有这一列随层级缩进，其余列固定对齐） -->
          <template v-if="column.key === 'node'">
            <span class="emt-node">
              <span
                v-for="i in record.depth"
                :key="`rail-${i}`"
                class="emt-tree-cell"
                :class="{ 'emt-tree-branch': i === record.depth }"
              />
              <button
                v-if="hasChildren(record)"
                type="button"
                class="emt-switcher"
                :title="isExpanded(record) ? '收起' : '展开'"
                @click.stop="toggle(record)"
              >
                <CaretDownOutlined v-if="isExpanded(record)" />
                <CaretRightOutlined v-else />
              </button>
              <span v-else class="emt-switcher emt-switcher-empty" />
              <img
                v-if="record.thumbnailCkfileOid"
                :src="ckFileStreamUrl(record.thumbnailCkfileOid)"
                class="emt-thumb"
                alt=""
              />
              <span v-else class="emt-thumb emt-thumb-empty" />
              <span class="emt-name" :title="record.cadName || record.name || record.fileName || '-'">
                {{ record.cadName || record.name || record.fileName || '-' }}
              </span>
            </span>
          </template>
          <template v-else-if="column.key === 'code'">
            <span class="emt-code" :title="record.code || '-'">{{ record.code || '-' }}</span>
          </template>
          <template v-else-if="column.key === 'version'">
            <span class="emt-version">{{ record.version || '-' }}</span>
          </template>
          <template v-else-if="column.key === 'assembly'">
            <a-tag v-if="record.children && record.children.length" class="emt-tag">
              装配 {{ record.children.length }}
            </a-tag>
            <span v-else class="emt-muted">-</span>
          </template>
        </template>
      </a-table>
      <a-empty v-else description="暂无装配成员数据" :image="false" class="emt-empty" />
    </div>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { CaretDownOutlined, CaretRightOutlined } from '@ant-design/icons-vue'
import { ckFileStreamUrl } from '@/api'

const props = defineProps({
  /** /api/eng-doc-structure/tree 返回的根 node */
  root: { type: Object, default: null }
})

const keyword = ref('')
const expandedKeys = ref([])
const searching = computed(() => !!keyword.value.trim())

/*
 * 表格式树：列固定对齐，只有第一列（CAD 名称）随层级缩进。
 * 之前每行自己 flex 排 缩略图/编码/名称/版本，四列都跟着层级右移，
 * 层级一深就参差、还容易出现横向滚动 —— 这是用户反馈的"模型树样式问题"。
 */
const columns = [
  { title: 'CAD 名称', key: 'node', ellipsis: false },
  { title: '编码', key: 'code', width: 138, ellipsis: true },
  { title: '版本', key: 'version', width: 62, align: 'center' },
  { title: '装配', key: 'assembly', width: 74, align: 'center' }
]

const totalCount = computed(() => {
  let count = 0
  const walk = (n) => {
    if (!n) return
    count++
    ;(n.children || []).forEach(walk)
  }
  walk(props.root)
  return count
})

function matches(node, kw) {
  return [node.code, node.cadName, node.name, node.fileName, node.version]
    .filter(Boolean)
    .some((v) => String(v).toLowerCase().includes(kw))
}

function filterNode(node, kw) {
  if (!node) return null
  const children = (node.children || [])
    .map((c) => filterNode(c, kw))
    .filter(Boolean)
  if (!kw || matches(node, kw) || children.length) {
    return { ...node, children }
  }
  return null
}

const treeData = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  const root = filterNode(props.root, kw)
  if (!root) return []

  const build = (n, depth) => ({
    ...n,
    // 行 key 必须稳定：折叠状态按它存；用 oid + 编码避免同名不同迭代撞 key
    key: `${n.engDocOid || 'node'}:${n.iterationOid || depth}:${n.code || ''}`,
    depth,
    children: (n.children || []).map((c) => build(c, depth + 1))
  })
  return [build(root, 0)]
})

function collectKeys(nodes, out = []) {
  nodes.forEach((n) => {
    out.push(n.key)
    collectKeys(n.children || [], out)
  })
  return out
}

// 首屏展开前两层；搜索时全展开（命中项的祖先链就是路径信息）
watch([() => props.root, keyword], () => {
  if (searching.value) {
    expandedKeys.value = collectKeys(treeData.value)
    return
  }
  const firstTwo = []
  const walk = (nodes, depth) => {
    nodes.forEach((n) => {
      if (depth < 2) firstTwo.push(n.key)
      walk(n.children || [], depth + 1)
    })
  }
  walk(treeData.value, 0)
  expandedKeys.value = firstTwo
}, { immediate: true })

function onExpand(expanded, record) {
  const key = record?.key
  if (!key) return
  const set = new Set(expandedKeys.value)
  if (expanded) set.add(key)
  else set.delete(key)
  expandedKeys.value = Array.from(set)
}

function hasChildren(record) {
  return !!(record?.children && record.children.length)
}

function isExpanded(record) {
  return !!record?.key && expandedKeys.value.includes(record.key)
}

function toggle(record) {
  onExpand(!isExpanded(record), record)
}
</script>

<style scoped>
.emt { display: flex; flex-direction: column; height: 100%; min-height: 0; }
.emt-header { display: flex; align-items: baseline; gap: 8px; margin-bottom: 8px; }
.emt-title { font-size: 16px; font-weight: 600; }
.emt-count { color: #6b7280; font-size: 12px; }
.emt-search { margin-bottom: 8px; }
.emt-tree { flex: 1; min-height: 0; overflow: auto; }

/* 树列内容：缩进虚线 + 展开箭头 + 缩略图 + 名称，整行一个 flex；虚线撑满行高才能上下接续 */
.emt-node { display: flex; align-items: center; min-width: 0; min-height: 32px; }
.emt-tree-cell {
  width: 12px;
  flex: none;
  align-self: stretch;
  position: relative;
}
.emt-tree-cell::before {
  content: '';
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  width: 0;
  border-left: 1px dashed #1677ff;
}
/* 当前层那一格画拐角：竖线 + 横向连线，连到自己的箭头/缩略图 */
.emt-tree-branch::after {
  content: '';
  position: absolute;
  left: 0;
  top: calc(50% - 0.5px);
  right: 0;
  height: 0;
  border-top: 1px dashed #1677ff;
}
.emt-switcher {
  width: 18px;
  flex: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 0;
  border: 0;
  background: transparent;
  color: #8c8c8c;
  font-size: 10px;
  cursor: pointer;
}
.emt-switcher:hover { color: #1677ff; }
.emt-switcher-empty { cursor: default; }
.emt-noop { display: none; }

/* 缩略图做小、去掉边框：它只是"认零件"的辅助，不该比名称更抢眼 */
.emt-thumb {
  width: 20px;
  height: 20px;
  object-fit: contain;
  flex: none;
  margin-right: 6px;
}
.emt-name {
  flex: 1;
  min-width: 0;
  font-size: 13px;
  color: #1f2937;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.emt-code {
  display: block;
  font-size: 12px;
  color: #1f2937;
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.emt-version { font-size: 12px; color: #374151; }
.emt-tag { margin: 0; font-size: 12px; }
.emt-muted { color: #bfbfbf; }
.emt-empty { margin-top: 80px; }

/* 行高收紧：装配树动辄几十上百行，一屏多看几行比"宽松"更实用；
   竖线要连续，单元格上下不留 padding，行高由 .emt-node 的 min-height 撑开 */
.emt-tree :deep(.ant-table-tbody > tr > td) { padding-top: 0; padding-bottom: 0; }
.emt-tree :deep(.ant-table-tbody > tr > td:first-child) { padding-left: 8px; }
.emt-tree :deep(.ant-table-thead > tr > th) {
  padding-top: 6px;
  padding-bottom: 6px;
  font-size: 12px;
  font-weight: 500;
  color: #6b7280;
  background: #fafafa;
}
</style>
