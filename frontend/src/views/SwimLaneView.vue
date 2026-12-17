<template>
  <div class="swimlane-view">
    <Teleport to="#tools">
      <el-segmented
        v-model="mode"
        class="mac-segmented"
        size="small"
        aria-label="泳道显示方式"
        :options="[{ label: '项目 × 状态', value: 'matrix' }, { label: '成员时间线', value: 'timeline' }]"
      />
      <FilterSelect v-if="mode === 'timeline'" v-model="viewDate" label="日期范围" size="small" class="date-select">
        <el-option label="近两周" :value="14" />
        <el-option label="近一个月" :value="30" />
        <el-option label="近三个月" :value="90" />
      </FilterSelect>
    </Teleport>

    <div v-if="mode === 'matrix' && batchTasks.length" class="matrix-actions" aria-label="泳道批量操作">
      <span>已选 {{ batchTasks.length }} 项</span>
      <FilterSelect v-model="batchAction" label="批量状态或负责人" size="small" class="matrix-action-select" :empty-values="[null, undefined]" filterable>
        <el-option label="批量状态 / 负责人" value="" />
        <el-option-group label="修改状态">
          <el-option v-for="status in statuses" :key="status.key" :label="status.label" :value="'status:' + status.key" />
        </el-option-group>
        <el-option-group label="分配成员">
          <el-option
            v-for="member in memberStore.members"
            :key="member.memberId"
            :label="'分配给 ' + member.nickname"
            :value="'assigneeId:' + member.memberId"
          />
        </el-option-group>
      </FilterSelect>
      <el-button class="btn btn-primary" :disabled="!batchAction || writing" @click="applyBatch" type="primary">应用</el-button>
      <el-button class="btn" :disabled="writing" @click="marked.clear()">清除选择</el-button>
    </div>
    <div v-if="mode === 'matrix'" v-loading="taskStore.loading" class="project-matrix-wrap">
      <table v-if="matrixRows.length" class="project-matrix" aria-label="项目泳道矩阵">
        <thead>
          <tr>
            <th scope="col">项目</th>
            <th v-for="status in statuses" :key="status.key" scope="col">
              <span class="matrix-status" :data-status="status.key">{{ status.label }}</span>
              <small>{{ matrixTasks.filter((task) => task.status === status.key).length }}</small>
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="lane in matrixRows" :key="lane.id">
            <th scope="row">
              <strong>{{ lane.name }}</strong
              ><small>{{ lane.tasks.length }} 项任务 · 进度 {{ lane.progress }}%</small>
            </th>
            <td
              v-for="status in statuses"
              :key="status.key"
              :class="{ 'matrix-over': hoverCell === lane.id + status.key }"
              @dragover="dragOver($event, lane.id, status.key)"
              @dragleave="leaveCell"
              @drop="dropTask($event, lane.id, status.key)"
            >
              <div v-for="task in lane.byStatus[status.key]" :key="task.id" class="matrix-card">
                <el-checkbox
                  v-if="editable(task)"
                  class="matrix-selection"
                  :aria-label="'选择 ' + task.title"
                  :model-value="marked.has(taskKey(task))"
                  :disabled="writing"
                  @click.stop
                  @change="toggleMark(task)"
                />
                <button
                  class="matrix-task"
                  :aria-pressed="selected === String(task.taskId || task.id)"
                  :data-task="String(task.taskId || task.id)"
                  :draggable="editable(task)"
                  @dragstart="startDrag($event, task)"
                  @dragend="clearDrag"
                  @click="openTask(task)"
                >
                  <strong>{{ task.title }}</strong>
                  <span class="matrix-meta"
                    ><span
                      >{{
                        task.assigneeName ||
                        memberStore.members.find((m) => m.memberId === task.assigneeId)?.nickname ||
                        '未分配'
                      }}{{ task.endDate ? ' · ' + task.endDate : '' }}</span
                    ><span>{{ task.progress || 0 }}%</span></span
                  >
                  <small v-if="task.status === 'BLOCKED' && task.description" class="matrix-description">{{
                    task.description
                  }}</small>
                </button>
              </div>
              <div v-if="!lane.byStatus[status.key].length" class="matrix-empty">暂无任务</div>
            </td>
          </tr>
        </tbody>
      </table>
      <div v-else-if="!taskStore.loading" class="empty-state">当前项目没有符合条件的任务</div>
    </div>
    <div v-else v-loading="taskStore.loading" class="swimlane-board">
      <div class="time-scale">
        <div class="lane-label-spacer">团队成员</div>
        <div class="time-ticks">
          <span
            v-for="tick in timeTicks"
            :key="tick.date"
            class="tick"
            :class="{ isToday: tick.isToday }"
            :style="{ width: `${tickWidth}px` }"
          >
            {{ tick.label }}
          </span>
        </div>
      </div>

      <div
        v-for="lane in swimLanes"
        :key="lane.memberId"
        class="swimlane-row"
        :style="{ height: lane.tasks.length * 40 + 16 + 'px' }"
      >
        <div class="lane-label">
          <el-avatar :size="24" class="member-av">
            {{ lane.memberName?.slice(0, 1) }}
          </el-avatar>
          <span class="lane-name">{{ lane.memberName || '未分配' }}</span>
        </div>

        <div class="lane-timeline" :style="{ width: totalTicksWidth + 'px' }">
          <div class="timeline-grid" :style="{ width: `${totalTicksWidth}px` }">
            <span
              v-for="tick in timeTicks"
              :key="tick.date"
              class="grid-cell"
              :class="{ isToday: tick.isToday, isWeekend: tick.isWeekend }"
              :style="{ width: `${tickWidth}px` }"
            />
          </div>

          <button
            v-for="(task, index) in lane.tasks"
            :key="task.id"
            :aria-pressed="selected === String(task.taskId || task.id)"
            :data-task="String(task.taskId || task.id)"
            :title="task.title"
            class="task-bar"
            :class="[`status-${task.status.toLowerCase()}`]"
            :style="getTaskBarStyle(task, index)"
            @click="openTask(task)"
          >
            <div class="task-bar-content">
              <span class="task-bar-title">{{ task.title }}</span>
              <span class="task-bar-progress" :style="{ width: `${task.progress}%` }" />
            </div>
          </button>
        </div>
      </div>

      <div v-if="!taskStore.loading && !swimLanes.length" class="empty-state">
        <span class="empty-icon"><HubIcon name="swimlane" :size="32" /></span>
        <p>当前时间范围内没有已排期任务</p>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import FilterSelect from '@/components/FilterSelect.vue'
import { ref, computed, watch } from 'vue'
import { useTaskStore, useMemberStore, useProjectStore, useAuthStore, useGanttStore } from '@/stores'
import type { Task } from '@/types'
import { taskApi } from '@/api'
import { isHandledApiError } from '@/api/sessionGuard'
import { ElMessage } from 'element-plus'
import dayjs from 'dayjs'
import { openDetail, selected } from '@/composables/useTaskSelection'

const taskStore = useTaskStore()
const memberStore = useMemberStore()

const projectStore = useProjectStore()
const authStore = useAuthStore()
const ganttStore = useGanttStore()
const mode = ref<'matrix' | 'timeline'>('matrix')
const statuses: { key: Task['status']; label: string }[] = [
  { key: 'TODO', label: '待处理' },
  { key: 'IN_PROGRESS', label: '进行中' },
  { key: 'DONE', label: '已完成' },
  { key: 'BLOCKED', label: '已阻塞' },
]
const matrixTasks = computed(() =>
  taskStore.tasks.filter((task) => {
    if (projectStore.currentProjectId && String(task.projectId) !== String(projectStore.currentProjectId)) return false
    const filter = ganttStore.taskFilter
    if (filter === 'blocked') return task.status === 'BLOCKED'
    if (filter === 'today') return task.endDate?.slice(0, 10) === dayjs().format('YYYY-MM-DD')
    if (filter === 'mine' || filter === 'owner') return (task.assigneeId || task.assignee_id) === authStore.memberId
    return true
  }),
)
const matrixRows = computed(() => {
  const buckets = new Map<string, Task[]>()
  for (const task of matrixTasks.value) {
    const id = String(task.projectId || '')
    if (!buckets.has(id)) buckets.set(id, [])
    buckets.get(id)!.push(task)
  }
  const projects = projectStore.projects.filter(
    (p) => !projectStore.currentProjectId || p.projectId === projectStore.currentProjectId,
  )
  return projects.map((p) => {
    const tasks = buckets.get(String(p.projectId)) || []
    const byStatus = { TODO: [] as Task[], IN_PROGRESS: [] as Task[], DONE: [] as Task[], BLOCKED: [] as Task[] }
    for (const task of tasks) byStatus[task.status]?.push(task)
    const progress = tasks.length
      ? Math.round(tasks.reduce((total, task) => total + (Number(task.progress) || 0), 0) / tasks.length)
      : 0
    return { id: String(p.projectId), name: p.name, tasks, byStatus, progress }
  })
})
const dragging = ref<Task | null>(null),
  hoverCell = ref(''),
  writing = ref(false)
const marked = ref(new Set<string>())
const batchAction = ref('')
const taskKey = (task: Task) => String(task.taskId || task.id)
const batchTasks = computed(() => matrixTasks.value.filter((task) => marked.value.has(taskKey(task)) && editable(task)))
watch([() => projectStore.currentProjectId, () => ganttStore.taskFilter, mode], () => {
  marked.value.clear()
  batchAction.value = ''
})
function toggleMark(task: Task) {
  if (!editable(task) || writing.value) return
  const id = taskKey(task)
  if (marked.value.has(id)) marked.value.delete(id)
  else marked.value.add(id)
}
async function applyBatch() {
  const ids = batchTasks.value.map(taskKey)
  const [field, value] = batchAction.value.split(':')
  if (writing.value || !ids.length || !value || !['status', 'assigneeId'].includes(field)) return
  if (field === 'status' && !statuses.some((status) => status.key === value)) return
  if (field === 'assigneeId' && !memberStore.members.some((member) => String(member.memberId) === value)) return
  writing.value = true
  const results = await Promise.allSettled(ids.map((id) => taskApi.update(id, { [field]: value })))
  const succeeded = results.filter((result) => result.status === 'fulfilled').length
  results.forEach((result, index) => {
    if (result.status === 'fulfilled') marked.value.delete(ids[index])
  })
  if (succeeded === ids.length) ElMessage.success('批量更新成功')
  else if (results.some((result) => result.status === 'rejected' && !isHandledApiError(result.reason))) {
    ElMessage.error('已更新 ' + succeeded + ' 项，' + (ids.length - succeeded) + ' 项失败')
  }
  try {
    await taskStore.fetchTasks(projectStore.currentProjectId)
  } finally {
    writing.value = false
  }
}
function editable(task: Task) {
  return authStore.canEditProjectById(task.projectId, projectStore.currentProjectId)
}
function clearDrag() {
  dragging.value = null
  hoverCell.value = ''
}
function startDrag(event: DragEvent, task: Task) {
  if (!editable(task) || writing.value) {
    event.preventDefault()
    return
  }
  dragging.value = task
  event.dataTransfer?.setData('text/plain', String(task.taskId || task.id))
}
function dragOver(event: DragEvent, projectId: string, status: Task['status']) {
  if (!dragging.value || writing.value || String(dragging.value.projectId) !== projectId) return
  event.preventDefault()
  hoverCell.value = projectId + status
}
function leaveCell(event: DragEvent) {
  if (event.relatedTarget instanceof Node && (event.currentTarget as HTMLElement).contains(event.relatedTarget)) return
  hoverCell.value = ''
}
async function dropTask(event: DragEvent, projectId: string, status: Task['status']) {
  event.preventDefault()
  const task = dragging.value
  clearDrag()
  if (!task || writing.value || String(task.projectId) !== projectId || task.status === status || !editable(task))
    return
  writing.value = true
  try {
    await taskApi.update(String(task.taskId || task.id), { status })
    await taskStore.fetchTasks(projectStore.currentProjectId)
    ElMessage.success('任务状态已更新')
  } catch (error) {
    if (!isHandledApiError(error)) ElMessage.error((error as Error)?.message || '更新失败')
  } finally {
    writing.value = false
  }
}

const viewDate = ref(30)
const tickWidth = 98

const timeTicks = computed(() => {
  const ticks = []
  const start = dayjs().subtract(2, 'day').startOf('day')
  for (let i = 0; i < viewDate.value + 5; i++) {
    const d = start.add(i, 'day')
    const weekMap = ['日', '一', '二', '三', '四', '五', '六']
    ticks.push({
      date: d.format('YYYY-MM-DD'),
      label: `${d.month() + 1}/${d.date()} ${weekMap[d.day()]}`,
      isToday: d.isSame(dayjs(), 'day'),
      isWeekend: d.day() === 0 || d.day() === 6,
    })
  }
  return ticks
})

const totalTicksWidth = computed(() => timeTicks.value.length * tickWidth)

const swimLanes = computed(() => {
  const members = memberStore.members
  const tasks = matrixTasks.value.filter(
    (task) =>
      task.startDate &&
      task.endDate &&
      task.startDate <= timeTicks.value.at(-1)!.date &&
      task.endDate >= timeTicks.value[0].date,
  )
  const lanes = members.map((m) => ({
    memberId: m.memberId,
    memberName: m.nickname,
    tasks: tasks.filter((t) => t.assigneeId === m.memberId),
  }))
  const unassigned = tasks.filter((t) => !t.assigneeId)
  if (unassigned.length) {
    lanes.push({ memberId: 'unassigned', memberName: '未分配', tasks: unassigned })
  }
  return lanes.filter((l) => l.tasks.length > 0)
})

function getTaskBarStyle(task: Task, index: number) {
  if (!task.startDate || !task.endDate) return { display: 'none' }
  const start = dayjs().subtract(2, 'day').startOf('day')
  const taskStart = dayjs(task.startDate).startOf('day')
  const taskEnd = dayjs(task.endDate).startOf('day')
  const offset = Math.max(0, taskStart.diff(start, 'day'))
  const duration = Math.min(timeTicks.value.length, taskEnd.diff(start, 'day') + 1) - offset
  if (duration <= 0) return { display: 'none' }
  return {
    top: 10 + index * 40 + 'px',
    left: `${offset * tickWidth + 8}px`,
    width: `${duration * tickWidth - 16}px`,
  }
}

function openTask(task: Task) {
  openDetail(String(task.taskId || task.id))
}
</script>
