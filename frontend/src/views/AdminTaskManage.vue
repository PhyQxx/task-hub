<template>
  <div class="task-manage">
    <Teleport to="#tools">
      <div class="filter-group">
        <el-input v-model="search" placeholder="搜索任务标题..." size="small" class="search-input" clearable />
        <FilterSelect v-model="filterStatus" label="状态" placeholder="所有状态" size="small" clearable class="filter-select">
          <el-option label="待处理" value="TODO" />
          <el-option label="进行中" value="IN_PROGRESS" />
          <el-option label="已完成" value="DONE" />
          <el-option label="已阻塞" value="BLOCKED" />
        </FilterSelect>
        <el-button type="primary" size="small" @click="openCreate">
          + 新增任务
        </el-button>
      </div>
    </Teleport>
    <div v-if="loadError" class="alert" role="alert">
      任务加载失败 <el-button @click="fetchTasks" link type="primary">
        重试
      </el-button>
    </div>

    <div class="card table-card">
      <ul v-if="compact" v-loading="loading" class="compact-table">
        <AdminCompactRow
          v-for="row in filteredTasks"
          :key="row.taskId || row.id"
          :task-id="String(row.taskId || row.id)"
          :title="row.title"
          :badge="statusLabel(row.status)"
          @remove="handleDelete(row)"
        >
          {{ row.progress ?? 0 }}% · {{ getProjectName(row.projectId || row.project_id) }} · ID {{ row.taskId || row.id }}
          <template #extra>
            {{ row.mappedAssignee }} · {{ row.priority }} · {{ row.startDate || '-' }} → {{ row.endDate || '-' }}
          </template>
        </AdminCompactRow>
        <li v-if="!loading && !loadError && !filteredTasks.length" class="empty-state" role="status">
          暂无数据
        </li>
      </ul>
      <el-table v-else v-loading="loading" :data="filteredTasks" style="width: 100%" height="100%">
        <el-table-column label="任务 ID" prop="taskId" width="100" />
        <el-table-column label="任务名称" min-width="240">
          <template #default="{ row }">
            <button
              class="task-cell"
              :aria-pressed="selected === String(row.taskId || row.id)"
              :data-task="String(row.taskId || row.id)"
              @click="openDrawer(row)"
            >
              <span class="task-title">{{ row.title }}</span>
              <div class="task-project">
                项目：{{ getProjectName(row.projectId || row.project_id) }}
              </div>
            </button>
          </template>
        </el-table-column>
        <el-table-column label="负责人" width="160">
          <template #default="{ row }">
            <div class="assignee-cell">
              <el-avatar :size="24" class="m-av">
                {{ row.mappedAssignee?.slice(0, 1) || '?' }}
              </el-avatar>
              <span class="m-nickname">{{ row.mappedAssignee }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="优先级" width="100">
          <template #default="{ row }">
            <span class="p-badge" :class="'p-' + row.priority?.toLowerCase()">{{ row.priority }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <span class="status-tag" :class="row.status?.toLowerCase()">{{ statusLabel(row.status) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="时间周期" width="200">
          <template #default="{ row }">
            <div class="time-cell">
              <span class="time-val">{{ row.startDate || '-' }}</span>
              <span class="time-sep">→</span>
              <span class="time-val">{{ row.endDate || '-' }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="76" fixed="right">
          <template #default="{ row }">
            <el-button link type="danger" @click="handleDelete(row)">
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog
      v-model="showCreate"
      :close-on-click-modal="false"
      :show-close="!creating"
      :close-on-press-escape="!creating"
      title="全站新增任务"
      width="500px"
      @opened="dialogFocus?.focus()"
    >
      <el-form :model="createForm" label-position="top">
        <el-form-item label="所属项目" required>
          <el-select v-model="createForm.projectId" placeholder="选择目标项目" style="width: 100%" filterable>
            <el-option v-for="p in projects" :key="p.projectId" :label="p.name" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-form-item label="任务标题" required>
          <el-input ref="dialogFocus" v-model="createForm.title" placeholder="请输入任务标题" />
        </el-form-item>
        <div style="display: grid; grid-template-columns: 1fr 1fr; gap: 16px">
          <el-form-item label="负责人">
            <el-select
              v-model="createForm.assigneeId"
              placeholder="留空以待智排"
              style="width: 100%"
              clearable
              filterable
            >
              <el-option v-for="m in members" :key="m.memberId" :label="m.nickname" :value="m.memberId" />
            </el-select>
          </el-form-item>
          <el-form-item label="优先级">
            <el-select v-model="createForm.priority" style="width: 100%">
              <el-option value="LOW" label="低" />
              <el-option value="MEDIUM" label="中" />
              <el-option value="HIGH" label="高" />
              <el-option value="URGENT" label="紧急" />
            </el-select>
          </el-form-item>
        </div>
        <div style="display: grid; grid-template-columns: 1fr 1fr; gap: 16px">
          <el-form-item label="开始日期">
            <el-date-picker v-model="createForm.startDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
          </el-form-item>
          <el-form-item label="截止日期">
            <el-date-picker v-model="createForm.endDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
          </el-form-item>
        </div>
        <el-form-item label="描述">
          <el-input v-model="createForm.description" type="textarea" :rows="3" placeholder="任务详细要求..." />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="creating" @click="showCreate = false">
          取消
        </el-button>
        <el-button type="primary" :loading="creating" @click="handleCreate">
          立即发布
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import FilterSelect from '@/components/FilterSelect.vue'
import AdminCompactRow from '@/components/AdminCompactRow.vue'
import { useCompactTable } from '@/composables/useCompactTable'
import { confirmRemoval } from '@/composables/confirmRemoval'
import { ref, onMounted, onBeforeUnmount, computed, reactive } from 'vue'
import { useTaskStore, useProjectStore } from '@/stores'
import { taskApi, projectApi, memberApi } from '@/api'
import { isHandledApiError } from '@/api/sessionGuard'
import { ElMessage } from 'element-plus'
import { openDetail, selected } from '@/composables/useTaskSelection'
import dayjs from 'dayjs'

const compact = useCompactTable()
const taskStore = useTaskStore(),
  projectStore = useProjectStore()
const tasks = ref<any[]>([])
const projects = ref<any[]>([])
const members = ref<any[]>([])
const loadError = ref(false)
const dialogFocus = ref()
const loading = ref(false)
const search = ref('')
const filterStatus = ref('')

const showCreate = ref(false)
const creating = ref(false)
const createForm = reactive({
  projectId: '',
  title: '',
  assigneeId: '',
  priority: 'MEDIUM',
  startDate: dayjs().format('YYYY-MM-DD'),
  endDate: dayjs().add(3, 'day').format('YYYY-MM-DD'),
  description: '',
})

const filteredTasks = computed(() => {
  return tasks.value.filter((t) => {
    const matchSearch = !search.value || t.title.toLowerCase().includes(search.value.toLowerCase())
    const matchStatus = !filterStatus.value || t.status === filterStatus.value
    return matchSearch && matchStatus
  })
})

function getProjectName(pid: string) {
  const p = projects.value.find((p) => p.projectId === pid)
  return p ? p.name : pid
}

function resolveNickname(userIdRaw: any) {
  if (!userIdRaw) return '未分配'
  const rawStr = String(userIdRaw)
  if (rawStr.includes('nickname=')) {
    const match = rawStr.match(/nickname=([^,\]\s]+)/)
    if (match) return match[1]
  }
  let targetId = rawStr
  if (rawStr.includes('memberId=')) {
    const match = rawStr.match(/memberId=([^,\]\s]+)/)
    if (match) targetId = match[1]
  }
  const m = members.value.find((m) => String(m.memberId) === String(targetId))
  if (m) return m.nickname
  return targetId.length > 15 ? '系统用户' : targetId
}

function statusLabel(s: string) {
  const map: any = { TODO: '待处理', IN_PROGRESS: '进行中', DONE: '已完成', BLOCKED: '已阻塞' }
  return map[s] || s
}

async function fetchTasks() {
  loadError.value = false
  loading.value = true
  try {
    const [tRes, pRes, mRes] = await Promise.all([taskApi.listAll(), projectApi.list(), memberApi.list()])
    projects.value = (pRes.data || []).map((p: any) => ({ ...p, projectId: p.projectId || p.id }))
    members.value = mRes.data || []
    tasks.value = (tRes.data || []).map((t: any) => ({
      ...t,
      mappedAssignee: resolveNickname(t.assigneeId || t.assignee_id),
    }))
  } catch (e) {
    loadError.value = true
  } finally {
    loading.value = false
  }
}

function openCreate() {
  Object.assign(createForm, {
    projectId: '',
    title: '',
    assigneeId: '',
    priority: 'MEDIUM',
    startDate: dayjs().format('YYYY-MM-DD'),
    endDate: dayjs().add(3, 'day').format('YYYY-MM-DD'),
    description: '',
  })
  showCreate.value = true
}

async function handleCreate() {
  if (!createForm.projectId || !createForm.title.trim()) {
    ElMessage.warning('请填写必填项')
    return
  }
  if (createForm.startDate && createForm.endDate && createForm.startDate > createForm.endDate)
    return ElMessage.warning('截止日期不能早于开始日期')
  creating.value = true
  try {
    await taskApi.create({
      ...createForm,
      assigneeId: createForm.assigneeId || undefined,
    })
    ElMessage.success('任务发布成功')
    showCreate.value = false
    fetchTasks()
    taskStore.fetchTasks(projectStore.currentProjectId)
  } catch (e: any) {
    if (!isHandledApiError(e)) ElMessage.error(e.message || '发布失败')
  } finally {
    creating.value = false
  }
}

function openDrawer(row: any) {
  openDetail(String(row.taskId || row.id))
}

async function handleDelete(row: any) {
  try {
    if (!(await confirmRemoval(`确定要永久删除任务「${row.title}」吗？`))) return
    await taskApi.delete(String(row.taskId || row.id))
    ElMessage.success('已删除')
    fetchTasks()
    taskStore.fetchTasks(projectStore.currentProjectId)
  } catch (e) {
    if (!isHandledApiError(e) && e instanceof Error) ElMessage.error(e.message || '操作失败')
  }
}

onMounted(() => {
  fetchTasks()
  window.addEventListener('task-updated', fetchTasks)
})
onBeforeUnmount(() => window.removeEventListener('task-updated', fetchTasks))
</script>

<style scoped>
.task-cell {
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.task-cell:hover .task-title {
  color: var(--primary);
}
.task-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--text);
  transition: color 0.2s;
}
.task-project {
  font-size: 12px;
  color: var(--text-faint);
}
.assignee-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
  color: var(--text-secondary);
}
.m-nickname {
  font-weight: 500;
}
.p-badge {
  font-size: 12px;
  font-weight: 800;
  padding: 1px 6px;
  border-radius: 4px;
  text-transform: uppercase;
}
.p-urgent {
  background: var(--danger-bg);
  color: var(--danger);
}
.p-high {
  background: var(--warning-bg);
  color: var(--warning);
}
.p-medium {
  background: var(--primary-bg);
  color: var(--primary);
}
.p-low {
  background: var(--surface-3);
  color: var(--text-faint);
}
.status-tag {
  font-size: 12px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 6px;
}
.status-tag.todo {
  background: var(--surface-3);
  color: var(--text-faint);
}
.status-tag.in_progress {
  background: var(--primary-bg);
  color: var(--primary);
}
.status-tag.done {
  background: var(--success-bg);
  color: var(--success);
}
.status-tag.blocked {
  background: var(--danger-bg);
  color: var(--danger);
}
.time-cell {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--text-muted);
}
.time-sep {
  opacity: 0.5;
}
</style>
