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
      <a-tree
        v-if="treeData.length"
        :tree-data="treeData"
        :expanded-keys="expandedKeys"
        :auto-expand-parent="searching"
        block-node
        @expand="onExpand"
      >
        <template #title="row">
          <span class="emt-node">
            <img
              v-if="row.thumbnailCkfileOid"
              :src="ckFileStreamUrl(row.thumbnailCkfileOid)"
              class="emt-thumb"
              alt=""
            />
            <span v-else class="emt-thumb emt-thumb-empty">—</span>
            <span class="emt-code" :title="row.code || '-'">{{ row.code || '-' }}</span>
            <span class="emt-name" :title="row.cadName || row.name || row.fileName || '-'">
              {{ row.cadName || row.name || row.fileName || '-' }}
            </span>
            <span class="emt-version" :title="row.version || '-'">{{ row.version || '-' }}</span>
            <a-tag v-if="row.children && row.children.length" class="emt-tag">
              装配 {{ row.children.length }}
            </a-tag>
          </span>
        </template>
      </a-tree>
      <a-empty v-else description="暂无装配成员数据" :image="false" class="emt-empty" />
    </div>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ckFileStreamUrl } from '@/api'

const props = defineProps({
  /** /api/eng-doc-structure/tree 返回的根 node */
  root: { type: Object, default: null }
})

const keyword = ref('')
const expandedKeys = ref([])
const searching = computed(() => !!keyword.value.trim())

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
    key: `${n.engDocOid || 'node'}:${n.iterationOid || depth}:${n.code || ''}`,
    title: n,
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

watch(() => props.root, () => {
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

function onExpand(keys) {
  expandedKeys.value = keys
}
</script>

<style scoped>
.emt { display: flex; flex-direction: column; height: 100%; }
.emt-header { display: flex; align-items: baseline; gap: 8px; margin-bottom: 8px; }
.emt-title { font-size: 16px; font-weight: 600; }
.emt-count { color: #6b7280; font-size: 12px; }
.emt-search { margin-bottom: 8px; }
.emt-tree { flex: 1; min-height: 0; overflow: auto; }
.emt-empty { margin-top: 80px; }
.emt-node { display: flex; align-items: center; gap: 10px; min-height: 32px; }
.emt-thumb { width: 28px; height: 28px; object-fit: contain; border: 1px solid #e5e7eb; border-radius: 4px; flex: none; }
.emt-thumb-empty { display: inline-flex; align-items: center; justify-content: center; color: #9ca3af; background: #f9fafb; }
.emt-code { width: 130px; flex: none; color: #1f2937; font-size: 12px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.emt-name { flex: 1; min-width: 0; font-size: 13px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.emt-version { width: 56px; flex: none; color: #374151; font-size: 12px; text-align: right; }
.emt-tag { flex: none; margin-left: 4px; }
</style>
