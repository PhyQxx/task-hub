<template>
  <div class="member-manage">
    <Teleport to="#tools">
      <el-button type="primary" size="small" @click="openAddMember">
        + 新增成员
      </el-button>
    </Teleport>
    <div v-if="loadError" class="alert" role="alert">
      成员加载失败 <el-button @click="fetchAll" link type="primary">
        重试
      </el-button>
    </div>

    <div class="card table-card">
      <ul v-if="compact" v-loading="loading" class="compact-table">
        <AdminCompactRow
          v-for="row in members"
          :key="row.memberId"
          :title="row.nickname"
          :badge="row.role === 'admin' ? '管理员' : '成员'"
          :disable-delete="row.memberId === authStore.memberId"
          @edit="editMember(row)"
          @remove="handleDelete(row)"
        >
          ID {{ row.memberId }} · 负载 {{ getMemberLoad(row.memberId) }}%
          <template #extra>
            手机号 {{ row.phone || '—' }}
          </template>
        </AdminCompactRow>
        <li v-if="!loading && !loadError && !members.length" class="empty-state" role="status">
          暂无数据
        </li>
      </ul>
      <el-table v-else v-loading="loading" :data="members" style="width: 100%" height="100%">
        <el-table-column label="成员" min-width="200">
          <template #default="{ row }">
            <div class="user-cell">
              <el-avatar :size="32" :style="{ background: getAvatarColor(row.nickname) }">
                {{ row.nickname?.slice(0, 1) }}
              </el-avatar>
              <div class="user-info">
                <div class="user-name">
                  {{ row.nickname }}
                </div>
                <div class="user-id">
                  ID: {{ row.memberId }}
                </div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="phone" label="手机号" width="150" />
        <el-table-column label="全局角色" width="120">
          <template #default="{ row }">
            <span class="role-badge" :class="'role-' + row.role.toLowerCase()">
              {{ row.role === 'admin' ? '管理员' : '成员' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="负载状态" width="180">
          <template #default="{ row }">
            <div class="load-cell">
              <el-progress
                :percentage="getMemberLoad(row.memberId)"
                :status="getLoadStatus(getMemberLoad(row.memberId))"
                :stroke-width="4"
              />
            </div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="124" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="editMember(row)">
              编辑
            </el-button>
            <el-button link type="danger" :disabled="row.memberId === authStore.memberId" @click="handleDelete(row)">
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog
      v-model="showDialog"
      :close-on-click-modal="false"
      :show-close="!saving"
      :close-on-press-escape="!saving"
      :title="isEdit ? '编辑成员' : '新增成员'"
      width="440px"
      @opened="dialogFocus?.focus()"
    >
      <el-form :model="form" label-position="top">
        <el-form-item label="昵称" required>
          <el-input ref="dialogFocus" v-model="form.nickname" placeholder="请输入成员昵称" />
        </el-form-item>
        <el-form-item label="手机号" required>
          <el-input v-model="form.phone" placeholder="用于登录的手机号" :disabled="isEdit" />
        </el-form-item>
        <el-form-item v-if="!isEdit" label="设置密码" required>
          <el-input v-model="form.password" type="password" placeholder="至少 6 位" show-password />
        </el-form-item>
        <el-form-item label="全局权限角色">
          <el-select v-model="form.role" style="width: 100%">
            <el-option label="系统管理员" value="admin" />
            <el-option label="普通成员" value="user" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="showDialog = false">
          取消
        </el-button>
        <el-button type="primary" :loading="saving" @click="saveMember">
          确认保存
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import AdminCompactRow from '@/components/AdminCompactRow.vue'
import { useCompactTable } from '@/composables/useCompactTable'
import { confirmRemoval } from '@/composables/confirmRemoval'
import { ref, onMounted, reactive } from 'vue'
import { memberApi, taskApi } from '@/api'
import { isHandledApiError } from '@/api/sessionGuard'
import { useMemberStore, useAuthStore } from '@/stores'
import { ElMessage } from 'element-plus'

const compact = useCompactTable()
const memberStore = useMemberStore()
const authStore = useAuthStore()
const members = ref<any[]>([])
const allTasks = ref<any[]>([])
const loadError = ref(false)
const dialogFocus = ref()
const loading = ref(false)
const saving = ref(false)
const showDialog = ref(false)
const isEdit = ref(false)

const form = reactive({
  memberId: '',
  nickname: '',
  phone: '',
  password: '',
  role: 'user',
})

function getMemberLoad(memberId: string) {
  const activeTasks = allTasks.value.filter(
    (t) => (t.assigneeId || t.assignee_id) === memberId && t.status !== 'DONE',
  ).length
  return Math.min(100, activeTasks * 25)
}

function getLoadStatus(load: number) {
  if (load > 80) return 'exception'
  if (load > 50) return 'warning'
  return 'success'
}

function getAvatarColor(name: string) {
  const colors = ['#5B8DEF', '#32d583', '#f5a623', '#ec5f5f', '#8b5cf6', '#ec4899']
  let hash = 0
  for (let i = 0; i < (name?.length || 0); i++) hash = name.charCodeAt(i) + ((hash << 5) - hash)
  return colors[Math.abs(hash) % colors.length]
}

async function fetchAll() {
  loadError.value = false
  loading.value = true
  try {
    const [mRes, tRes] = await Promise.all([memberApi.list(), taskApi.listAll()])
    members.value = mRes.data || []
    allTasks.value = tRes.data || []
  } catch {
    loadError.value = true
  } finally {
    loading.value = false
  }
}

function openAddMember() {
  isEdit.value = false
  Object.assign(form, { memberId: '', nickname: '', phone: '', password: '', role: 'user' })
  showDialog.value = true
}

function editMember(m: any) {
  isEdit.value = true
  Object.assign(form, {
    memberId: m.memberId,
    nickname: m.nickname,
    phone: m.phone,
    role: m.role || 'user',
    password: '',
  })
  showDialog.value = true
}

async function saveMember() {
  if (!form.nickname || !form.phone) {
    ElMessage.warning('请填写必填项')
    return
  }
  if (!isEdit.value && !form.password) {
    ElMessage.warning('请设置初始密码')
    return
  }

  saving.value = true
  try {
    if (isEdit.value) {
      await memberApi.update(form.memberId, {
        nickname: form.nickname,
        role: form.role,
      })
    } else {
      await memberApi.create({
        nickname: form.nickname,
        phone: form.phone,
        password: form.password,
        role: form.role,
      })
    }
    ElMessage.success('操作成功')
    showDialog.value = false
    fetchAll()
    memberStore.fetchMembers().catch(() => ElMessage.error('成员列表更新失败'))
  } catch (e: any) {
    if (!isHandledApiError(e)) ElMessage.error(e.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function handleDelete(m: any) {
  try {
    if (!(await confirmRemoval(`确定要移除成员「${m.nickname}」吗？该操作不可撤销。`))) return
    await memberApi.delete(m.memberId)
    ElMessage.success('成员已移除')
    fetchAll()
    memberStore.fetchMembers().catch(() => ElMessage.error('成员列表更新失败'))
  } catch (e) {
    if (!isHandledApiError(e) && e instanceof Error) ElMessage.error(e.message || '操作失败')
  }
}

onMounted(fetchAll)
</script>

<style scoped>
.user-cell {
  display: flex;
  align-items: center;
  gap: 12px;
}
.user-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--text);
}
.user-id {
  font-size: 12px;
  color: var(--text-faint);
}
.role-badge {
  font-size: 12px;
  font-weight: 700;
  padding: 2px 8px;
  border-radius: 6px;
}
.role-admin {
  background: rgba(167, 139, 250, 0.15);
  color: var(--primary);
}
.role-user {
  background: var(--surface-3);
  color: var(--text-secondary);
}
.load-cell {
  width: 100px;
}
</style>
