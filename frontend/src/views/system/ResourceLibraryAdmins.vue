<template>
  <div class="rla-page">
    <div class="rla-intro">
      为各企业资源库维护<b>管理员清单</b>：清单内的用户对该资源库具备<b>管理员级权限</b>
      （可新增 / 编辑 / 删除 / 入库该资源库的内容，等同于租户管理员操作该资源库内容）。
      仅租户管理员可维护本清单。
    </div>

    <a-spin :spinning="loading">
      <a-table
        :columns="columns"
        :data-source="libraries"
        :pagination="false"
        row-key="containerOid"
        size="small"
        class="rla-table"
      >
        <template #bodyCell="{ column, record }">
          <template v-if="column.key === 'library'">
            <span class="rla-lib-name">{{ record.name }}</span>
            <a-tag color="blue" size="small" class="rla-lib-code">{{ record.code }}</a-tag>
          </template>
          <template v-else-if="column.key === 'admins'">
            <span v-if="record.admins && record.admins.length" class="rla-admin-list">
              <a-tag
                v-for="admin in record.admins"
                :key="admin.userId"
                color="geekblue"
                closable
                :title="`${admin.displayName || admin.userId}（${admin.userId}）`"
                @close.prevent="handleRemove(record, admin)"
              >
                {{ admin.displayName || admin.userId }}（{{ admin.userId }}）
              </a-tag>
            </span>
            <span v-else class="rla-empty">暂无管理员</span>
          </template>
          <template v-else-if="column.key === 'add'">
            <div class="rla-add-row">
              <a-select
                v-model:value="selectedUsers[record.containerOid]"
                :options="optionsFor(record)"
                show-search
                option-filter-prop="label"
                allow-clear
                placeholder="选择要添加的用户"
                size="small"
                style="width: 240px"
              />
              <a-button
                type="primary"
                size="small"
                :loading="addingKey === record.containerOid"
                @click="handleAdd(record)"
              >
                添加
              </a-button>
            </div>
          </template>
        </template>
      </a-table>
    </a-spin>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { message, Modal } from 'ant-design-vue'
import {
  getResourceLibraryAdmins,
  addResourceLibraryAdmin,
  removeResourceLibraryAdmin,
  getAllUsers,
} from '@/api'

const loading = ref(false)
const libraries = ref([])
const users = ref([])
const addingKey = ref('')
const selectedUsers = reactive({})

const columns = [
  { title: '资源库', key: 'library', width: 190 },
  { title: '管理员清单', key: 'admins' },
  { title: '添加管理员', key: 'add', width: 340 },
]

/** 选项：排除已在清单内的用户 */
function optionsFor(lib) {
  const existing = new Set((lib.admins || []).map(a => a.userId))
  return users.value
    .filter(u => u.username && !existing.has(u.username))
    .map(u => ({
      value: u.username,
      label: u.displayName ? `${u.displayName}（${u.username}）` : u.username,
    }))
}

async function load() {
  loading.value = true
  try {
    const [adminsRes, usersRes] = await Promise.all([
      getResourceLibraryAdmins(),
      getAllUsers().catch(() => null),
    ])
    if (adminsRes?.code === 200) {
      libraries.value = adminsRes.data || []
    } else {
      message.error(adminsRes?.message || '加载资源库管理员清单失败')
    }
    const list = (usersRes?.code === 200 && Array.isArray(usersRes.data)) ? usersRes.data : []
    users.value = list.filter(u => u && u.username)
  } catch (e) {
    message.error(e?.response?.data?.message || '加载资源库管理员清单失败')
  } finally {
    loading.value = false
  }
}

async function handleAdd(lib) {
  const userId = selectedUsers[lib.containerOid]
  if (!userId) {
    message.warning('请先选择用户')
    return
  }
  addingKey.value = lib.containerOid
  try {
    const res = await addResourceLibraryAdmin(lib.containerOid, userId)
    if (res?.code === 200) {
      message.success('已添加到管理员清单')
      selectedUsers[lib.containerOid] = undefined
      await load()
    } else {
      message.error(res?.message || '添加失败')
    }
  } catch (e) {
    message.error(e?.response?.data?.message || '添加失败')
  } finally {
    addingKey.value = ''
  }
}

function handleRemove(lib, admin) {
  Modal.confirm({
    title: '移除资源库管理员',
    content: `确认将 ${admin.displayName || admin.userId}（${admin.userId}）从「${lib.name}」管理员清单移除？`,
    okText: '移除',
    cancelText: '取消',
    onOk: async () => {
      try {
        const res = await removeResourceLibraryAdmin(lib.containerOid, admin.userId)
        if (res?.code === 200) {
          message.success('已移除')
          await load()
        } else {
          message.error(res?.message || '移除失败')
        }
      } catch (e) {
        message.error(e?.response?.data?.message || '移除失败')
      }
    },
  })
}

onMounted(load)
</script>

<style scoped>
.rla-page { padding: 4px 8px; }
.rla-intro {
  margin-bottom: 14px;
  padding: 10px 12px;
  background: #fafafa;
  border: 1px solid #f0f0f0;
  border-radius: 6px;
  font-size: 12px;
  color: #595959;
  line-height: 1.8;
  max-width: 860px;
}
.rla-table { max-width: 980px; }
.rla-lib-name { font-weight: 600; margin-right: 8px; }
.rla-lib-code { margin-inline-end: 0; }
.rla-admin-list { display: inline-flex; flex-wrap: wrap; gap: 6px; }
.rla-admin-list :deep(.ant-tag) { margin-inline-end: 0; }
.rla-empty { font-size: 12px; color: #bfbfbf; }
.rla-add-row { display: flex; align-items: center; gap: 8px; }
</style>
