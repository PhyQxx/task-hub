<template>
  <div class="kanban-view">
    <Teleport to="#tools">
      <el-input ref="searchInput" v-model="filterKeyword" class="search-input" placeholder="搜索任务" clearable>
        <template #prefix>
          <HubIcon name="search" />
        </template>
      </el-input>
      <button v-if="!viewer" class="btn btn-primary" @click="openTask()">
        <HubIcon name="add" />新建任务
      </button>
    </Teleport>
    <div class="gantt-tools">
      <div class="segmented">
        <button :aria-pressed="dimension === 'status'" @click="dimension = 'status'">
          按状态
        </button>
        <button :aria-pressed="dimension === 'member'" @click="dimension = 'member'">
          按成员
        </button>
      </div>
      <FilterSelect ref="assigneeSelect" v-model="filterAssignee" label="负责人" placeholder="负责人" clearable size="small" style="width: 124px">
        <el-option v-for="m in memberStore.members" :key="m.memberId" :label="m.nickname" :value="m.memberId" />
      </FilterSelect>
      <span class="spacer" />
      <span v-if="viewer" class="muted">只读</span>
      <button class="icon-btn" aria-label="任务统计" title="任务统计" :aria-expanded="stats" @click="stats = !stats">
        <HubIcon name="chart" />
      </button>
    </div>
    <StatsBar v-if="stats" />
    <span class="sr-only" role="status" aria-live="polite" aria-atomic="true">{{ filteredTasks.length }} 项</span>
    <!-- 空态仅作为看板上方的一行提示，四列始终渲染，保持结构与拖入能力 -->
    <div v-if="!taskStore.loading && !taskStore.error && !filteredTasks.length" class="board-notice" role="status">
      {{ filterKeyword || filterAssignee ? '没有匹配的任务' : '还没有任务' }}
      <button v-if="filterKeyword" class="btn" @click="clearSearch">
        清空搜索
      </button>
      <button v-if="filterAssignee" class="btn" @click="clearAssignee">
        清除筛选
      </button>
    </div>
    <SkeletonBoard v-if="taskStore.loading && !taskStore.tasks.length" type="kanban" :cols="columns.length" />
    <div
      v-else
      ref="board"
      class="kanban-board"
      :style="{ gridTemplateColumns: `repeat(${columns.length}, minmax(var(--column-width),1fr))` }"
    >
      <div
        v-for="col in columns"
        :key="col.key"
        class="kanban-col"
        :class="{ 'is-drag-over': dragOverCol === col.key }"
      >
        <div class="kanban-col-header">
          <el-avatar v-if="dimension === 'member' && col.key !== 'unassigned'" :size="20" class="col-av">
            {{ col.label.slice(0, 1) }}
          </el-avatar>
          <span v-else-if="dimension === 'status'" class="status-dot" :class="'status-' + col.dotClass" />
          <span class="col-title">{{ col.label }}</span>
          <span class="col-count">{{ getTasks(col.key).length }}</span>
        </div>

        <div class="kanban-cards" @dragover.prevent="onDragOver(col.key)" @drop="onDrop(col.key)">
          <div
            v-for="task in getTasks(col.key)"
            :key="task.id"
            class="kanban-card"
            :class="{
              'is-blocked': task.status === 'BLOCKED',
              'is-selected': selectedTasks.has(String(task.taskId || task.id)),
              'is-dragging': dragTaskId === String(task.taskId || task.id),
            }"
            :draggable="canEditTask(task)"
            @contextmenu.prevent="canEditTask(task) && showCtxMenu($event, task)"
            @dragstart="onDragStart(task, col.key)"
            @dragend="onDragEnd"
          >
            <label v-if="canEditTask(task)" class="card-selection" @click.stop @dragstart.prevent.stop>
              <input
                type="checkbox"
                :aria-label="'批量选择 ' + task.title"
                :checked="selectedTasks.has(String(task.taskId || task.id))"
                @change="toggleSelect(task)"
              >
            </label>
            <button
              class="card-content"
              :title="task.title"
              :data-task="String(task.taskId || task.id)"
              :aria-pressed="selected === String(task.taskId || task.id)"
              @click="openTask(task)"
            >
              <div class="card-title">
                {{ task.title }}
              </div>
              <div class="card-meta">
                <div class="meta-left">
                  <span class="priority-badge" :class="priorityTag(task.priority)">
                    {{ priorityLabel(task.priority) }}
                  </span>
                </div>
                <div class="meta-right">
                  <span v-if="task.endDate" class="due-date">{{ task.endDate.slice(5) }}</span>
                  <el-avatar v-if="dimension === 'status' && assignee(task)" :size="18" class="assignee-av">
                    {{ assignee(task)?.slice(0, 1) }}
                  </el-avatar>
                  <span v-else-if="dimension === 'member'" class="status-icon" :title="task.status">
                    {{ statusIcon(task.status) }}
                  </span>
                </div>
              </div>
            </button>
          </div>
          <div v-if="!getTasks(col.key).length" class="empty-state">
            {{ viewer ? '暂无任务' : '拖拽任务至此' }}
          </div>
        </div>
      </div>
    </div>

    <Transition name="fade-slide">
      <div v-if="selectedTasks.size > 0" class="batch-floating-bar">
        <span class="selection-count">已选择 {{ selectedTasks.size }}</span>
        <div class="bar-sep" />
        <button class="btn btn-ghost" @click="showBatchStatus = true">
          更新状态
        </button>
        <button class="btn btn-ghost" @click="showBatchAssign = true">
          指派负责人
        </button>
        <button
          v-if="isAdmin"
          :disabled="batchLoading"
          class="btn btn-ghost text-danger"
          @click="handleBatchDelete"
        >
          删除
        </button>
        <div class="bar-sep" />
        <button class="btn btn-primary btn-sm" @click="selectedTasks.clear()">
          取消
        </button>
      </div>
    </Transition>

    <Teleport to="body">
      <div
        v-if="ctxVisible"
        class="ctx-menu"
        :style="{ left: ctxX + 'px', top: ctxY + 'px' }"
        @keydown.esc.stop="hideCtx"
      >
        <button class="ctx-item" @click="ctxEdit">
          编辑详情
        </button>
        <div class="ctx-sep" />
        <div class="ctx-group-label">
          变更状态
        </div>
        <button v-for="col in statuses" :key="col.key" class="ctx-item" @click="ctxChangeStatus(col.key)">
          {{ col.label }}
        </button>
        <div v-if="isAdmin" class="ctx-sep" />
        <button
          v-if="isAdmin"
          class="ctx-item text-danger"
          @click="ctxDelete"
        >
          删除任务
        </button>
      </div>
    </Teleport>
    <!-- 批量更新状态 -->
    <el-dialog
      v-model="showBatchStatus"
      :close-on-click-modal="false"
      :show-close="!batchLoading"
      :close-on-press-escape="!batchLoading"
      title="批量更新状态"
      width="320px"
    >
      <el-select v-model="batchStatus" style="width: 100%">
        <el-option label="待处理" value="TODO" />
        <el-option label="进行中" value="IN_PROGRESS" />
        <el-option label="已完成" value="DONE" />
        <el-option label="已阻塞" value="BLOCKED" />
      </el-select>
      <template #footer>
        <el-button :disabled="batchLoading" @click="showBatchStatus = false">
          取消
        </el-button>
        <el-button type="primary" :loading="batchLoading" @click="handleBatchUpdate({ status: batchStatus })">
          确认更新
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="showBatchAssign"
      :close-on-click-modal="false"
      :show-close="!batchLoading"
      :close-on-press-escape="!batchLoading"
      title="批量指派负责人"
      width="320px"
    >
      <el-select v-model="batchAssigneeId" placeholder="选择成员" style="width: 100%" clearable>
        <el-option v-for="m in memberStore.members" :key="m.memberId" :label="m.nickname" :value="m.memberId" />
      </el-select>
      <template #footer>
        <el-button :disabled="batchLoading" @click="showBatchAssign = false">
          取消
        </el-button>
        <el-button type="primary" :loading="batchLoading" @click="handleBatchUpdate({ assigneeId: batchAssigneeId })">
          确认指派
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="showEdit"
      :close-on-click-modal="false"
      :show-close="!creating"
      :close-on-press-escape="!creating"
      title="新建任务"
      width="480px"
      @opened="titleInput?.focus()"
    >
      <el-form label-position="top" @submit.prevent>
        <el-form-item label="所属项目" required>
          <el-select v-model="form.projectId" placeholder="选择项目" style="width: 100%">
            <el-option v-for="p in editableProjects" :key="p.projectId" :label="p.name" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-form-item label="任务名称" required>
          <el-input ref="titleInput" v-model="form.title" placeholder="任务标题" />
        </el-form-item>
        <div style="display: grid; grid-template-columns: 1fr 1fr; gap: 12px">
          <el-form-item label="优先级">
            <el-select v-model="form.priority">
              <el-option value="LOW" label="低" />
              <el-option value="MEDIUM" label="中" />
              <el-option value="HIGH" label="高" />
              <el-option value="URGENT" label="紧急" />
            </el-select>
          </el-form-item>
          <el-form-item label="截止日期">
            <el-date-picker v-model="form.endDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
          </el-form-item>
        </div>
      </el-form>
      <template #footer>
        <el-button :disabled="creating" @click="showEdit = false">
          取消
        </el-button>
        <el-button type="primary" :loading="creating" @click="handleSave">
          立即创建
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import FilterSelect from '@/components/FilterSelect.vue'
import { confirmRemoval } from '@/composables/confirmRemoval'
import { nextTick, ref, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { useProjectStore, useTaskStore, useMemberStore, useAuthStore } from '@/stores'
import { taskApi } from '@/api'
import { isHandledApiError } from '@/api/sessionGuard'
import { canCreateTaskInScope, canDeleteTask, getEditableProjects } from '@/utils/permissions'
import type { Task } from '@/types'
import { ElMessage } from 'element-plus'

import StatsBar from '@/components/StatsBar.vue'
import { openDetail, selected } from '@/composables/useTaskSelection'
import SkeletonBoard from '@/components/SkeletonBoard.vue'

const projectStore = useProjectStore()
const taskStore = useTaskStore()
const memberStore = useMemberStore()
const authStore = useAuthStore()
const stats = ref(false),
  creating = ref(false)
const isAdmin = computed(() => canDeleteTask(authStore.role))
const editableProjects = computed(() =>
  getEditableProjects(
    projectStore.projects,
    authStore.role,
    authStore.projectRoles,
    projectStore.currentProjectId,
    authStore.projectRole,
  ),
)
const canCreateTask = computed(() =>
  canCreateTaskInScope(
    authStore.role,
    projectStore.currentProjectId,
    projectStore.projects,
    authStore.projectRoles,
    authStore.projectRole,
  ),
)
const viewer = computed(() => !canCreateTask.value)
function canEditTask(task: Task) {
  return authStore.canEditProjectById(
    task.projectId || (task as any).project_id || projectStore.currentProjectId,
    projectStore.currentProjectId,
  )
}
function assignee(task: Task) {
  return task.assigneeName || memberStore.members.find((m) => m.memberId === task.assigneeId)?.nickname
}

const dimension = ref<'status' | 'member'>('status')

const filterKeyword = ref('')
const searchInput = ref<{ focus: () => void }>()
async function clearSearch() {
  filterKeyword.value = ''
  await nextTick()
  searchInput.value?.focus()
}
const filterAssignee = ref('')
const board = ref<HTMLElement>()
const assigneeSelect = ref<InstanceType<typeof FilterSelect>>()
async function clearAssignee() {
  filterAssignee.value = ''
  await nextTick()
  const first = board.value?.querySelector<HTMLButtonElement>('[data-task]')
  if (first) first.focus()
  else assigneeSelect.value?.focus()
}

const filteredTasks = computed(() => {
  let tasks = taskStore.tasks
  if (filterKeyword.value) {
    const kw = filterKeyword.value.toLowerCase()
    tasks = tasks.filter((t) => t.title.toLowerCase().includes(kw))
  }
  if (filterAssignee.value) {
    tasks = tasks.filter((t) => (t.assigneeId || t.assignee_id) === filterAssignee.value)
  }
  return tasks
})

const statuses = [
  { key: 'TODO', label: '待处理', dotClass: 'pending' },
  { key: 'IN_PROGRESS', label: '进行中', dotClass: 'progress' },
  { key: 'DONE', label: '已完成', dotClass: 'done' },
  { key: 'BLOCKED', label: '已阻塞', dotClass: 'blocked' },
]
const columns = computed<{ key: string; label: string; dotClass?: string }[]>(() => {
  if (dimension.value === 'status') {
    return statuses
  } else {
    const members = memberStore.members.map((m) => ({
      key: m.memberId,
      label: m.nickname,
    }))
    return [...members, { key: 'unassigned', label: '未分配' }]
  }
})

function getTasks(colKey: string) {
  if (dimension.value === 'status') {
    return filteredTasks.value.filter((t) => t.status === colKey)
  } else {
    if (colKey === 'unassigned') {
      return filteredTasks.value.filter((t) => !t.assigneeId && !t.assignee_id)
    }
    return filteredTasks.value.filter((t) => (t.assigneeId || t.assignee_id) === colKey)
  }
}

function statusIcon(status: string) {
  return { TODO: '○', IN_PROGRESS: '◐', DONE: '✓', BLOCKED: '⚠' }[status] || '○'
}

function priorityTag(p: string) {
  return { URGENT: 'tag-p0', HIGH: 'tag-p1', MEDIUM: 'tag-p2', LOW: 'tag-p2' }[p] || 'tag-p2'
}
function priorityLabel(p: string) {
  return { URGENT: 'P0', HIGH: 'P1', MEDIUM: 'P2', LOW: 'P3' }[p] || 'P2'
}

const dragTaskId = ref<string | null>(null)
const dragFromCol = ref<string | null>(null)
const dragOverCol = ref<string | null>(null)

function onDragStart(task: any, fromCol: string) {
  dragTaskId.value = String(task.taskId || task.id)
  dragFromCol.value = fromCol
}
function onDragEnd() {
  dragTaskId.value = null
  dragFromCol.value = null
  dragOverCol.value = null
}
function onDragOver(colKey: string) {
  dragOverCol.value = colKey
}
async function onDrop(toCol: string) {
  dragOverCol.value = null
  if (!dragTaskId.value || !dragFromCol.value) return
  if (dragFromCol.value === toCol) return

  const updateData: any = {}
  if (dimension.value === 'status') {
    updateData.status = toCol
  } else {
    updateData.assigneeId = toCol === 'unassigned' ? null : toCol
  }

  const draggedTask = taskStore.tasks.find((t) => String(t.taskId || t.id) === dragTaskId.value)
  if (draggedTask && !canEditTask(draggedTask)) {
    dragTaskId.value = null
    dragFromCol.value = null
    return
  }

  try {
    await taskApi.update(dragTaskId.value, updateData)
    ElMessage.success('任务已更新')
    await taskStore.fetchTasks(projectStore.currentProjectId)
  } catch (e) {
    if (!isHandledApiError(e)) ElMessage.error((e as Error)?.message || '更新失败')
  }
  dragTaskId.value = null
  dragFromCol.value = null
}

const titleInput = ref()
const showEdit = ref(false)
const form = ref({
  projectId: '',
  title: '',
  status: 'TODO',
  assigneeId: '',
  priority: 'MEDIUM',
  endDate: '',
  description: '',
})

function openTask(task?: Task) {
  if (task) {
    openDetail(String(task.taskId || task.id))
  } else {
    if (!canCreateTask.value) return
    const defaultProjectId =
      projectStore.currentProjectId &&
      authStore.canEditProjectById(projectStore.currentProjectId, projectStore.currentProjectId)
        ? projectStore.currentProjectId
        : editableProjects.value[0]?.projectId || ''
    if (!defaultProjectId) return ElMessage.warning('请先选择项目')
    form.value = {
      projectId: defaultProjectId,
      title: '',
      status: 'TODO',
      assigneeId: '',
      priority: 'MEDIUM',
      endDate: '',
      description: '',
    }
    showEdit.value = true
  }
}

async function handleSave() {
  if (!form.value.title.trim()) {
    ElMessage.warning('请输入任务名称')
    return
  }
  const targetProjectId = form.value.projectId || projectStore.currentProjectId
  if (!targetProjectId) {
    ElMessage.warning('请选择项目')
    return
  }
  try {
    creating.value = true
    const data = {
      ...form.value,
      projectId: targetProjectId,
      assigneeId: form.value.assigneeId || undefined,
    }
    const created = await taskApi.create(data)
    showEdit.value = false
    await taskStore.fetchTasks(projectStore.currentProjectId)
    const id = created.data?.taskId
    const row = Array.from(document.querySelectorAll<HTMLElement>('.kanban-board [data-task]')).find(
      (el) => el.dataset.task === id,
    )
    if (row) {
      selected.value = id
      row.scrollIntoView({ block: 'nearest', inline: 'nearest' })
      row.focus({ preventScroll: true })
    }
    ElMessage.success(
      !row && (filterKeyword.value || filterAssignee.value) ? '已创建任务，当前筛选可能隐藏新任务' : '任务已创建',
    )
  } catch (e) {
    if (!isHandledApiError(e)) ElMessage.error((e as Error)?.message || '保存失败')
  } finally {
    creating.value = false
  }
}

const ctxVisible = ref(false)
const ctxX = ref(0)
const ctxY = ref(0)
const ctxTask = ref<Task | null>(null)

function showCtxMenu(e: MouseEvent, task: Task) {
  ctxTask.value = task
  ctxX.value = Math.min(e.clientX, window.innerWidth - 200)
  ctxY.value = Math.max(0, Math.min(e.clientY, window.innerHeight - 300))
  ctxVisible.value = true
  requestAnimationFrame(() => document.querySelector<HTMLElement>('.ctx-menu button')?.focus())
}
function hideCtx() {
  if (ctxVisible.value && document.activeElement?.closest('.ctx-menu')) {
    const id = String(ctxTask.value?.taskId || ctxTask.value?.id)
    Array.from(document.querySelectorAll<HTMLElement>('.kanban-board [data-task]'))
      .find((el) => el.dataset.task === id)
      ?.focus({ preventScroll: true })
  }
  ctxVisible.value = false
}
function ctxEdit() {
  if (ctxTask.value) openTask(ctxTask.value)
  hideCtx()
}
async function ctxChangeStatus(status: string) {
  if (!ctxTask.value) return
  try {
    await taskApi.update(String(ctxTask.value.taskId || ctxTask.value.id), { status })
  } catch (e) {
    if (!isHandledApiError(e)) ElMessage.error((e as Error)?.message || '状态更新失败')
    return
  }
  await taskStore.fetchTasks(projectStore.currentProjectId)
  hideCtx()
}
async function ctxDelete() {
  if (!ctxTask.value || !isAdmin.value) return
  try {
    if (!(await confirmRemoval('确认删除「' + ctxTask.value.title + '」？此操作不可撤销。'))) return
    await taskApi.delete(String(ctxTask.value.taskId || ctxTask.value.id))
    await taskStore.fetchTasks(projectStore.currentProjectId)
  } catch (e) {
    if (!isHandledApiError(e) && e instanceof Error) ElMessage.error(e.message || '操作失败')
  }
  hideCtx()
}

const selectedTasks = ref(new Set<string>())
const showBatchStatus = ref(false)
const showBatchAssign = ref(false)
const batchStatus = ref('TODO')
const batchAssigneeId = ref('')
const batchLoading = ref(false)

function toggleSelect(task: any) {
  const id = String(task.taskId || task.id)
  if (selectedTasks.value.has(id)) selectedTasks.value.delete(id)
  else selectedTasks.value.add(id)
}

async function handleBatchUpdate(data: any) {
  batchLoading.value = true
  try {
    const ids = Array.from(selectedTasks.value)
    await Promise.all(ids.map((id) => taskApi.update(id, data)))
    ElMessage.success('批量更新成功')
    selectedTasks.value.clear()
    showBatchStatus.value = false
    showBatchAssign.value = false
    await taskStore.fetchTasks(projectStore.currentProjectId)
  } catch (e) {
    if (!isHandledApiError(e)) ElMessage.error((e as Error)?.message || '部分任务更新失败')
  } finally {
    batchLoading.value = false
  }
}

async function handleBatchDelete() {
  if (!isAdmin.value) return
  try {
    if (!(await confirmRemoval(`确认删除选中的 ${selectedTasks.value.size} 个任务？此操作不可撤销。`))) return
    batchLoading.value = true
    const ids = Array.from(selectedTasks.value)
    await Promise.all(ids.map((id) => taskApi.delete(id)))
    ElMessage.success('批量删除成功')
    selectedTasks.value.clear()
    await taskStore.fetchTasks(projectStore.currentProjectId)
  } catch (e) {
    if (!isHandledApiError(e) && e instanceof Error) ElMessage.error(e.message || '操作失败')
  } finally {
    batchLoading.value = false
  }
}

function escapeMenu(e: KeyboardEvent) {
  if (e.key === 'Escape' && ctxVisible.value && !document.querySelector('.el-message-box')) {
    e.stopImmediatePropagation()
    hideCtx()
  }
}
function dismiss(e: PointerEvent) {
  if (!(e.target as Element)?.closest('.ctx-menu')) hideCtx()
}
onMounted(() => {
  window.addEventListener('pointerdown', dismiss)
  window.addEventListener('keydown', escapeMenu, true)
})
onBeforeUnmount(() => window.removeEventListener('pointerdown', dismiss))
onBeforeUnmount(() => window.removeEventListener('keydown', escapeMenu, true))
watch(
  () => projectStore.currentProjectId,
  () => {
    selectedTasks.value.clear()
    hideCtx()
  },
)
</script>
