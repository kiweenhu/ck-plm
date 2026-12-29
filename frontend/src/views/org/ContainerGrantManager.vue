<template>
  <div class="cg-page">
    <!-- 页头 -->
    <div class="cg-header">
      <div class="cg-header-left">
        <h3 class="cg-title">容器授权</h3>
        <span class="cg-subtitle">容器 × 角色 × 对象 → 预设档位：按容器团队已加入的角色授权并限定授权对象（模型定义树节点），匹配角色的用户自动生效，权限按容器树单向继承</span>
      </div>
      <div class="cg-header-right">
        <span class="cg-switch-label">容器权限模式</span>
        <a-switch
          :checked="settings.enabled"
          :loading="switchLoading"
          checked-children="已启用"
          un-checked-children="未启用"
          @change="handleToggle"
        />
      </div>
    </div>

    <!-- 灰度开关说明 -->
    <a-alert
      class="cg-alert"
      :type="settings.enabled ? 'success' : 'warning'"
      show-icon
      :message="settings.enabled
        ? '容器权限模式已启用：对象按「所属容器链上的授权」判定，未授权用户默认不可见/不可写（管理员豁免）。'
        : '容器权限模式未启用：当前仍按旧行为校验（本页可提前维护授权数据，开启后立即生效）。'"
    />

    <!-- 容器选择 + 统计 -->
    <div class="cg-toolbar">
      <a-select
        v-model:value="containerOid"
        class="cg-container-select"
        :options="containerOptions"
        :loading="containersLoading"
        show-search
        option-filter-prop="label"
        placeholder="选择容器（产品系列 / 产品型号 / 资源库）"
        @change="onContainerChange"
      />
      <div class="cg-stats">
        <div class="cg-stat-item">
          <TeamOutlined class="cg-stat-icon" />
          <span class="cg-stat-value">{{ grants.length }}</span>
          <span class="cg-stat-label">当前授权</span>
        </div>
        <a-divider type="vertical" style="height:20px" />
        <span class="cg-stat-label">当前容器：{{ currentContainerLabel || '未选择' }}</span>
      </div>
    </div>

    <!-- 档位说明 -->
    <div class="cg-profile-hint">
      <a-tag color="volcano">ADMIN 管理：读 / 下载 / 创建 / 编辑 / 检出 / 删除</a-tag>
      <a-tag color="blue">CONTRIBUTOR 编辑：读 / 下载 / 创建 / 编辑 / 检出</a-tag>
      <a-tag color="cyan">REVIEWER 评审：读 / 下载</a-tag>
      <a-tag>VIEWER 只读：读</a-tag>
    </div>

    <!-- 授权表格 -->
    <div class="cg-table-wrapper">
      <DataTable
        :columns="columns"
        :data-source="grants"
        :loading="grantsLoading"
        search-placeholder="搜索角色 / 对象 / 档位..."
        :search-fields="['roleName', 'roleCode', 'profile', 'objectTypeName', 'objectTypeCode']"
        :enable-resize="true"
        :show-column-toggle="true"
        :max-height="420"
        row-key="oid"
        size="middle"
      >
        <template #toolbar>
          <a-button type="primary" size="small" :disabled="!containerOid" @click="showAddModal">
            <template #icon><PlusOutlined /></template>
            添加授权
          </a-button>
        </template>

        <template #bodyCell="{ column, record }">
          <template v-if="column.key === 'objectType'">
            <span v-if="record.objectTypeCode">{{ record.objectTypeName || record.objectTypeCode }}</span>
            <span v-else class="cg-muted">全部对象类型</span>
            <span v-if="record.objectTypeCode" class="cg-muted">（{{ record.objectTypeCode }}）</span>
          </template>
          <template v-else-if="column.key === 'role'">
            <span>{{ record.roleName || record.roleCode }}</span>
            <span class="cg-muted">（{{ record.roleCode }}）</span>
          </template>
          <template v-else-if="column.key === 'profile'">
            <a-tag :color="profileColor(record.profile)">{{ profileLabel(record.profile) }}</a-tag>
          </template>
          <template v-else-if="column.key === 'createdAt'">
            <span class="cg-muted">{{ formatTime(record.createdAt) }}</span>
          </template>
          <template v-else-if="column.key === 'action'">
            <a-popconfirm
              :title="`确认移除该容器上的「${record.roleName || record.roleCode}」授权？`"
              ok-text="移除"
              cancel-text="取消"
              @confirm="handleRemove(record)"
            >
              <a-button type="link" size="small" danger>
                <template #icon><DeleteOutlined /></template>
                移除
              </a-button>
            </a-popconfirm>
          </template>
        </template>
      </DataTable>
    </div>

    <!-- 添加授权弹窗 -->
    <a-modal
      v-model:open="addModalVisible"
      title="添加容器授权"
      @ok="handleAdd"
      :confirm-loading="addLoading"
      width="500px"
      :mask-closable="false"
    >
      <a-form layout="vertical">
        <a-form-item label="容器角色" required>
          <a-select
            v-model:value="selectedRoleCode"
            show-search
            placeholder="选择容器团队已加入的角色"
            :options="availableRoleOptions"
            option-filter-prop="label"
            :loading="availableRolesLoading"
            size="large"
            style="width: 100%"
            @change="onRoleChange"
          />
          <div v-if="!availableRolesLoading && availableRoles.length === 0" class="cg-form-warn">
            该容器团队暂无可授权角色，请先为容器团队添加成员并分配角色
          </div>
          <div v-else class="cg-form-hint">
            仅可添加容器团队已加入的角色；授权按角色生效，匹配该角色（全局角色或团队角色）的用户自动获得对应权限
          </div>
        </a-form-item>
        <a-form-item label="授权对象" required>
          <a-tree-select
            :value="selectedObjectTypeCodes"
            :tree-data="typeTreeData"
            :loading="typeTreeLoading"
            :tree-default-expand-all="true"
            multiple
            show-search
            tree-node-filter-prop="title"
            allow-clear
            placeholder="选择授权对象（可多选，或选「全部对象类型」）"
            :dropdown-style="{ maxHeight: '360px', overflow: 'auto' }"
            size="large"
            style="width: 100%"
            @change="onObjectTypesChange"
          />
          <div class="cg-form-hint">
            可多选模型定义树节点；选父类型（如 PART）对全部子类型生效；选「全部对象类型」一次性授权所有对象（不限对象类型）
          </div>
        </a-form-item>
        <a-form-item label="权限集" required>
          <a-select
            v-model:value="selectedProfile"
            placeholder="选择权限集（档位）"
            :options="profileOptions"
            size="large"
            style="width: 100%"
          />
          <div class="cg-form-hint">
            由租户管理员选择该角色在此容器上的权限集：ADMIN 管理 / CONTRIBUTOR 编辑 / REVIEWER 评审 / VIEWER 只读
          </div>
        </a-form-item>
        <a-form-item label="目标容器">
          <span class="cg-muted">{{ currentContainerLabel }}</span>
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { message } from 'ant-design-vue'
import { PlusOutlined, TeamOutlined, DeleteOutlined } from '@ant-design/icons-vue'
import DataTable from '@/components/DataTable.vue'
import {
  getContainerGrants,
  getContainerAvailableRoles,
  addContainerGrant,
  removeContainerGrant,
  getContainerPermissionSettings,
  updateContainerPermissionSettings,
  getProductLines,
  getProductModels,
  getResourceRoot,
  getResourceChildren,
  getTypeDefinitionTree
} from '@/api'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()
userStore.init()

// ==================== 灰度开关 ====================
const settings = ref({ enabled: false, capabilityCode: 'CONTAINER_PERMISSION' })
const switchLoading = ref(false)

async function loadSettings() {
  try {
    const res = await getContainerPermissionSettings()
    if (res.code === 200 && res.data) {
      settings.value = { ...settings.value, ...res.data }
    }
  } catch { /* 拦截器已提示 */ }
}

async function handleToggle(checked) {
  const target = !!checked
  switchLoading.value = true
  try {
    const res = await updateContainerPermissionSettings(target)
    if (res.code === 200) {
      settings.value.enabled = target
      message.success(target ? '已启用容器权限模式' : '已关闭容器权限模式，回退旧行为')
    } else {
      message.error(res.message || '切换失败')
    }
  } catch { /* 拦截器已提示 */ }
  finally { switchLoading.value = false }
}

// ==================== 容器清单 ====================
const containersLoading = ref(false)
const containerOptions = ref([])
const containerMeta = ref({})
const containerOid = ref('')

const currentContainerLabel = computed(() => {
  const hit = containerOptions.value.find(o => o.value === containerOid.value)
  return hit ? hit.label : ''
})

async function loadContainers() {
  containersLoading.value = true
  try {
    const [linesRes, modelsRes, rootRes, childrenRes] = await Promise.all([
      getProductLines(),
      getProductModels(),
      getResourceRoot(),
      getResourceChildren()
    ])
    const options = []
    const meta = {}
    const pushOption = (item, typeName, containerType) => {
      if (!item || !item.oid) return
      options.push({
        value: item.oid,
        label: `[${typeName}] ${item.name || item.code}（${item.code || item.oid.slice(0, 8)}）`,
        containerType
      })
      meta[item.oid] = { containerType, name: item.name, code: item.code }
    }
    for (const item of (linesRes?.code === 200 ? linesRes.data || [] : [])) {
      pushOption(item, '系列', 'PRODUCT_LINE')
    }
    for (const item of (modelsRes?.code === 200 ? modelsRes.data || [] : [])) {
      pushOption(item, '型号', 'PRODUCT_MODEL')
    }
    if (rootRes?.code === 200 && rootRes.data) {
      pushOption(rootRes.data, '资源库', 'CORP_RESOURCE')
    }
    for (const item of (childrenRes?.code === 200 ? childrenRes.data || [] : [])) {
      pushOption(item, '资源库', 'CORP_RESOURCE')
    }
    containerOptions.value = options
    containerMeta.value = meta
  } catch { /* 拦截器已提示 */ }
  finally { containersLoading.value = false }
}

// ==================== 授权列表 ====================
const grants = ref([])
const grantsLoading = ref(false)
const columns = [
  { title: '角色', key: 'role', width: 240 },
  { title: '授权对象', key: 'objectType', width: 220 },
  { title: '档位', key: 'profile', width: 160 },
  { title: '创建人', dataIndex: 'creator', key: 'creator', width: 120 },
  { title: '创建时间', key: 'createdAt', width: 170 },
  { title: '操作', key: 'action', width: 100 }
]

function profileColor(profile) {
  switch (profile) {
    case 'ADMIN': return 'volcano'
    case 'CONTRIBUTOR': return 'blue'
    case 'REVIEWER': return 'cyan'
    default: return 'default'
  }
}

function profileLabel(profile) {
  switch (profile) {
    case 'ADMIN': return 'ADMIN 管理'
    case 'CONTRIBUTOR': return 'CONTRIBUTOR 编辑'
    case 'REVIEWER': return 'REVIEWER 评审'
    default: return 'VIEWER 只读'
  }
}

function formatTime(value) {
  if (!value) return '-'
  return String(value).replace('T', ' ').slice(0, 19)
}

async function fetchGrants() {
  if (!containerOid.value) {
    grants.value = []
    return
  }
  grantsLoading.value = true
  try {
    const res = await getContainerGrants(containerOid.value)
    if (res.code === 200) {
      grants.value = res.data || []
    } else {
      grants.value = []
      message.error(res.message || '获取容器授权失败')
    }
  } catch {
    grants.value = []
  } finally { grantsLoading.value = false }
}

// ==================== 可授权角色（容器团队已加入的角色） ====================
const availableRoles = ref([])
const availableRolesLoading = ref(false)
const availableRoleOptions = computed(() => availableRoles.value.map(r => ({
  value: r.roleCode,
  label: `${r.roleName || r.roleCode}（${r.roleCode}）`
})))

async function loadAvailableRoles() {
  if (!containerOid.value) {
    availableRoles.value = []
    return
  }
  availableRolesLoading.value = true
  try {
    const res = await getContainerAvailableRoles(containerOid.value)
    availableRoles.value = res.code === 200 ? (res.data || []) : []
  } catch {
    availableRoles.value = []
  } finally { availableRolesLoading.value = false }
}

function onContainerChange() {
  fetchGrants()
  loadAvailableRoles()
}

// ==================== 添加授权 ====================
const addModalVisible = ref(false)
const addLoading = ref(false)
const selectedRoleCode = ref(null)
const selectedObjectTypeCodes = ref([])
const selectedProfile = ref(null)
const profileOptions = [
  { value: 'ADMIN', label: 'ADMIN 管理（读 / 下载 / 创建 / 编辑 / 检出 / 删除）' },
  { value: 'CONTRIBUTOR', label: 'CONTRIBUTOR 编辑（读 / 下载 / 创建 / 编辑 / 检出）' },
  { value: 'REVIEWER', label: 'REVIEWER 评审（读 / 下载）' },
  { value: 'VIEWER', label: 'VIEWER 只读（读）' }
]

// 授权对象候选：业务配置 → 模型定义树（仅启用节点）
const typeTreeData = ref([])
const typeTreeLoading = ref(false)

function toTypeTreeData(nodes) {
  const result = []
  for (const node of nodes || []) {
    if (!node || !node.code || node.enabled === false) continue
    const children = toTypeTreeData(node.children)
    result.push({
      value: node.code,
      key: node.oid || node.code,
      title: `${node.name || node.code}（${node.code}）`,
      children: children.length ? children : undefined
    })
  }
  return result
}

async function loadTypeTree() {
  typeTreeLoading.value = true
  try {
    const res = await getTypeDefinitionTree()
    if (res.code === 200) {
      // 首项「全部对象类型」= 一次性授权所有对象（提交 '*'，后端按空对象类型存储）
      typeTreeData.value = [
        { value: '*', key: '__ALL__', title: '全部对象类型（不限）' },
        ...toTypeTreeData(res.data || [])
      ]
    }
  } catch { /* 拦截器已提示 */ }
  finally { typeTreeLoading.value = false }
}

/** 多选：「全部对象类型」与其他节点互斥 */
function onObjectTypesChange(vals) {
  const next = Array.isArray(vals) ? [...vals] : []
  const prev = selectedObjectTypeCodes.value || []
  if (next.includes('*') && next.length > 1) {
    selectedObjectTypeCodes.value = prev.includes('*') && !next.every(v => v === '*')
      ? next.filter(v => v !== '*')
      : ['*']
  } else {
    selectedObjectTypeCodes.value = next
  }
}

function onRoleChange(roleCode) {
  const hit = availableRoles.value.find(r => r.roleCode === roleCode)
  selectedProfile.value = hit?.profile || 'VIEWER'
}

function showAddModal() {
  if (!containerOid.value) {
    message.warning('请先选择容器')
    return
  }
  selectedRoleCode.value = null
  selectedObjectTypeCodes.value = []
  selectedProfile.value = null
  addModalVisible.value = true
  loadAvailableRoles()
  if (typeTreeData.value.length === 0) loadTypeTree()
}

async function handleAdd() {
  if (!selectedRoleCode.value) {
    message.warning('请选择容器角色')
    return
  }
  if (!selectedObjectTypeCodes.value || selectedObjectTypeCodes.value.length === 0) {
    message.warning('请选择授权对象（可多选）')
    return
  }
  if (!selectedProfile.value) {
    message.warning('请选择权限集')
    return
  }
  addLoading.value = true
  try {
    const res = await addContainerGrant({
      containerOid: containerOid.value,
      containerType: containerMeta.value[containerOid.value]?.containerType,
      roleCode: selectedRoleCode.value,
      objectTypeCodes: selectedObjectTypeCodes.value,
      profile: selectedProfile.value
    })
    if (res.code === 200) {
      message.success('已添加容器授权')
      addModalVisible.value = false
      await fetchGrants()
    } else {
      message.error(res.message || '添加授权失败')
    }
  } catch { /* 拦截器已提示 */ }
  finally { addLoading.value = false }
}

async function handleRemove(record) {
  try {
    const res = await removeContainerGrant(record.oid)
    if (res.code === 200) {
      message.success('已移除容器授权')
      await fetchGrants()
    } else {
      message.error(res.message || '移除失败')
    }
  } catch { /* 拦截器已提示 */ }
}

onMounted(async () => {
  await loadSettings()
  await loadContainers()
})
</script>

<style scoped>
.cg-page {
  height: 100%;
  display: flex;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
}

.cg-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 0 10px;
  flex-shrink: 0;
  gap: 12px;
}

.cg-header-left {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
}

.cg-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  color: #1a1a2e;
  white-space: nowrap;
}

.cg-subtitle {
  font-size: 12px;
  color: #8c8c8c;
}

.cg-header-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.cg-switch-label {
  font-size: 13px;
  color: #595959;
}

.cg-alert {
  margin-bottom: 10px;
  flex-shrink: 0;
}

.cg-toolbar {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 8px 12px;
  background: #fafafa;
  border: 1px solid #f0f0f0;
  border-radius: 6px;
  margin-bottom: 8px;
  flex-shrink: 0;
}

.cg-container-select {
  width: 420px;
  max-width: 55%;
}

.cg-stats {
  display: flex;
  align-items: center;
  gap: 10px;
}

.cg-stat-item {
  display: flex;
  align-items: center;
  gap: 5px;
}

.cg-stat-icon {
  font-size: 14px;
  color: #1677ff;
}

.cg-stat-value {
  font-size: 14px;
  font-weight: 700;
  color: #1a1a2e;
  min-width: 20px;
  text-align: center;
}

.cg-stat-label {
  font-size: 12px;
  color: #8c8c8c;
}

.cg-profile-hint {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 8px;
  flex-shrink: 0;
}

.cg-table-wrapper {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.cg-muted {
  color: #8c8c8c;
  font-size: 12px;
}

.cg-form-hint {
  color: #999;
  font-size: 12px;
  margin-top: 4px;
  line-height: 1.5;
}

.cg-form-warn {
  color: #fa8c16;
  font-size: 12px;
  margin-top: 4px;
  line-height: 1.5;
}
</style>
