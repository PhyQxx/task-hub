<template>
  <div class="gantt-view">
    <Teleport to="#tools">
      <el-input ref="searchInput" v-model="filterKeyword" class="search-input" placeholder="搜索任务" clearable>
        <template #prefix>
          <HubIcon name="search" />
        </template>
      </el-input>
      <button
        ref="filterToggle"
        class="icon-btn"
        title="筛选"
        aria-label="筛选"
        :aria-expanded="filters"
        :class="{ active: filtering || filters }"
        @click="filters = !filters"
      >
        <HubIcon name="filter" />
      </button>
      <el-button v-if="!viewer" class="btn btn-primary" @click="openCreateTask" type="primary"><HubIcon name="add" />新建任务</el-button>
    </Teleport>
    <div class="gantt-tools">
      <el-segmented
        v-model="ganttDim"
        class="mac-segmented"
        size="small"
        aria-label="甘特图分组"
        :options="[{ label: '按任务', value: 'task' }, { label: '按人', value: 'member' }]"
      />
      <div class="segmented scale-buttons">
        <button
          v-for="scale in timeScales"
          :key="scale.key"
          :aria-pressed="timeScale === scale.key"
          @click="timeScale = scale.key"
        >
          {{ scale.label }}
        </button>
      </div>
      <el-dropdown class="compact-actions" trigger="click" popper-class="touch-menu">
        <el-button class="btn" :aria-label="'时间刻度，' + scaleLabel">
          {{ scaleLabel }}<HubIcon name="down" :size="14" />
        </el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item
              v-for="scale in timeScales"
              :key="scale.key"
              :aria-current="timeScale === scale.key"
              @click="timeScale = scale.key"
            >
              {{ scale.label }}
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
      <span v-if="viewer" class="muted">只读</span>
      <span class="spacer" />
      <el-dropdown class="compact-actions" trigger="click" popper-class="touch-menu">
        <el-button class="icon-btn" aria-label="更多时间轴操作">
          <HubIcon name="more" />
        </el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item v-if="isAdmin" @click="showSmartSchedule = true">
              <HubIcon name="magic" />智能排程
            </el-dropdown-item>
            <el-dropdown-item v-if="canViewRisk" @click="showRisk = true">项目风险</el-dropdown-item>
            <el-dropdown-item @click="stats = !stats">
              <HubIcon name="chart" />{{ stats ? '收起统计' : '统计与分布' }}
            </el-dropdown-item>
            <el-dropdown-item @click="reload"> <HubIcon name="refresh" />刷新 </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
      <el-button v-if="canViewRisk" class="btn btn-ghost" @click="showRisk = true">
        项目风险
      </el-button>
      <el-button
        v-if="isAdmin"
        class="btn btn-ghost"
        title="智能排程"
        aria-label="智能排程"
        @click="showSmartSchedule = true"
      >
        <HubIcon name="magic" /><span class="optional">智能排程</span>
      </el-button>
      <el-button
        class="icon-btn"
        title="统计与分布"
        aria-label="统计与分布"
        :aria-expanded="stats"
        @click="stats = !stats"
      >
        <HubIcon name="chart" />
      </el-button>
      <el-button class="icon-btn" title="刷新" aria-label="刷新" @click="reload">
        <HubIcon name="refresh" />
      </el-button>
    </div>
    <div v-if="filters" class="filters">
      <FilterSelect v-model="filterStatus" label="状态" placeholder="状态" clearable size="small" style="width: 120px">
        <el-option label="待处理" value="TODO" />
        <el-option label="进行中" value="IN_PROGRESS" />
        <el-option label="已完成" value="DONE" />
        <el-option label="已阻塞" value="BLOCKED" />
      </FilterSelect>
      <FilterSelect
        v-model="filterPriority"
        label="优先级"
        placeholder="优先级"
        clearable
        size="small"
        style="width: 120px"
      >
        <el-option label="低" value="LOW" />
        <el-option label="中" value="MEDIUM" />
        <el-option label="高" value="HIGH" />
        <el-option label="紧急" value="URGENT" />
      </FilterSelect>
      <FilterSelect
        v-model="filterAssignee"
        label="负责人"
        placeholder="负责人"
        clearable
        size="small"
        style="width: 140px"
      >
        <el-option v-for="m in memberStore.members" :key="m.memberId" :label="m.nickname" :value="m.memberId" />
      </FilterSelect>

      <el-button class="btn" :disabled="!filtering" @click="clearFilters">清除筛选</el-button>
    </div>
    <div v-if="stats" class="summary">
      <StatsBar />
      <div v-if="memberTaskCount.length" class="gantt-dimension">
        <div class="dimension-title">任务分布</div>
        <div class="dimension-bars">
          <div v-for="m in memberTaskCount" :key="m.name" class="dimension-bar-item">
            <span class="dimension-name">{{ m.name }}</span>
            <div class="dimension-bar-track">
              <div class="dimension-bar-fill" :style="{ width: m.percent + '%', background: m.color }" />
            </div>
            <span class="dimension-count">{{ m.count }}</span>
          </div>
        </div>
      </div>
    </div>
    <div v-if="ganttStore.error" role="alert" class="alert">
      {{ ganttStore.error }} <el-button @click="reload" link type="primary">重试</el-button>
    </div>
    <section v-loading="ganttStore.loading" class="plot" aria-label="甘特图时间轴">
      <div ref="ganttContainer" class="gantt-container" @wheel.capture="scrollTimeline" @focusin="followRow" />
      <div v-if="!count && !ganttStore.loading && !ganttStore.error" class="empty-state">
        <HubIcon name="gantt" :size="32" />
        <p>
          {{
            filtering || filterKeyword
              ? '没有匹配的任务'
              : ganttStore.ganttData.tasks.length
                ? '暂无已排期任务'
                : '还没有任务'
          }}
        </p>
        <el-button v-if="filtering" class="btn" @click="clearFilters">清除筛选</el-button>
        <el-button v-if="filterKeyword" class="btn" @click="clearSearch">清空搜索</el-button>
        <el-button v-if="!viewer && !filtering && !filterKeyword" class="btn" @click="openCreateTask">新建任务</el-button>
      </div>
    </section>
    <footer class="plot-caption">
      <span role="status" aria-live="polite" aria-atomic="true">{{ count }} 项</span>
      <span v-for="item in legend" :key="item.key"><i :class="item.key" />{{ item.name }} {{ item.count }}</span>
    </footer>
    <!-- 创建任务弹窗 -->
    <el-dialog
      v-model="showCreateTask"
      :close-on-click-modal="false"
      :show-close="!creating"
      :close-on-press-escape="!creating"
      title="新建任务"
      width="520px"
      :append-to-body="true"
      @opened="titleInput?.focus()"
    >
      <el-form :model="taskForm" label-width="80px">
        <el-form-item label="项目" required>
          <el-select v-model="taskForm.projectId" placeholder="选择项目" style="width: 100%">
            <el-option v-for="p in editableProjects" :key="p.projectId" :label="p.name" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-form-item label="任务名称" required>
          <el-input
            ref="titleInput"
            v-model="taskForm.title"
            placeholder="请输入任务名称"
            @keyup.enter="!creating && !$event.isComposing && handleCreateTask()"
          />
        </el-form-item>
        <el-form-item label="负责人">
          <el-input :value="authStore.nickname || authStore.memberId" disabled />
        </el-form-item>
        <el-form-item label="开始日期">
          <el-date-picker v-model="taskForm.startDate" type="date" format="YYYY-MM-DD" value-format="YYYY-MM-DD" />
        </el-form-item>
        <el-form-item label="截止日期">
          <el-date-picker v-model="taskForm.endDate" type="date" format="YYYY-MM-DD" value-format="YYYY-MM-DD" />
        </el-form-item>
        <el-form-item label="优先级">
          <el-select v-model="taskForm.priority">
            <el-option label="低" value="LOW" />
            <el-option label="中" value="MEDIUM" />
            <el-option label="高" value="HIGH" />
            <el-option label="紧急" value="URGENT" />
          </el-select>
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="taskForm.description" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="creating" @click="showCreateTask = false"> 取消 </el-button>
        <el-button type="primary" :loading="creating" @click="handleCreateTask"> 创建 </el-button>
      </template>
    </el-dialog>

    <ProjectRiskDialog
      v-if="canViewRisk"
      v-model:visible="showRisk"
      :project-id="projectStore.currentProjectId"
      :project-name="projectStore.currentProject?.name || '当前项目'"
    />

    <AiScheduleDialog
      v-if="allowSmartSchedule && aiCapabilities.schedule"
      v-model:visible="showSmartSchedule"
      :project-id="projectStore.currentProjectId"
      :project-name="projectStore.currentProject?.name || ''"
      @applied="reload"
    />
    <SmartScheduleModal
      v-else-if="allowSmartSchedule"
      :visible="showSmartSchedule"
      @close="showSmartSchedule = false"
      @applied="reload"
    />
  </div>
</template>

<script setup lang="ts">
import FilterSelect from '@/components/FilterSelect.vue'
import { nextTick, computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import gantt from 'dhtmlx-gantt'
import 'dhtmlx-gantt/codebase/dhtmlxgantt.css'
import { useAuthStore, useGanttStore, useMemberStore, useProjectStore, useTaskStore } from '@/stores'
import { taskApi } from '@/api'
import { isHandledApiError } from '@/api/sessionGuard'
import { canCreateTaskInScope, canManageGanttLinks, canSmartSchedule, getEditableProjects } from '@/utils/permissions'
import dayjs from 'dayjs'
import StatsBar from '@/components/StatsBar.vue'
import SmartScheduleModal from '@/components/SmartScheduleModal.vue'
import AiScheduleDialog from '@/components/AiScheduleDialog.vue'
import ProjectRiskDialog from '@/components/ProjectRiskDialog.vue'
import { useAiCapabilities } from '@/composables/useAiCapabilities'
import { ElMessage } from 'element-plus'
import { openDetail, selected } from '@/composables/useTaskSelection'
import { formatGanttSubrow } from '@/utils/ganttDate'
const taskStore = useTaskStore()
const stats = ref(false),
  filters = ref(false),
  count = ref(0),
  creating = ref(false)
const titleInput = ref()
const projectStore = useProjectStore()
const ganttStore = useGanttStore()
const memberStore = useMemberStore()
const authStore = useAuthStore()

// 角色与权限判断（与后端 §4 规则表严格一致）
const isAdmin = computed(() => canSmartSchedule(authStore.role))
const allowSmartSchedule = isAdmin
const allowManageLinks = computed(() => canManageGanttLinks(authStore.role))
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
const filtering = computed(
  () => !!(ganttStore.taskFilter || filterStatus.value || filterPriority.value || filterAssignee.value),
)

const ganttContainer = ref<HTMLElement>()

const showCreateTask = ref(false)

const showSmartSchedule = ref(false)
const showRisk = ref(false)
const aiCapabilities = useAiCapabilities()
const canViewRisk = computed(() => {
  const id = projectStore.currentProjectId
  const role = authStore.projectRoles[id] || authStore.projectRole
  return aiCapabilities.value.projectRisk && !!id && (isAdmin.value || ['owner', 'member', 'viewer'].includes(role))
})
watch(canViewRisk, (allowed) => { if (!allowed) showRisk.value = false }, { flush: 'sync' })
const timeScale = ref<'day' | 'week' | 'month' | 'quarter'>('week')
const ganttDim = ref<'task' | 'member'>('task')
// 高级筛选
const filterKeyword = ref('')
const searchInput = ref<{ focus: () => void }>()
async function clearSearch() {
  filterKeyword.value = ''
  await nextTick()
  searchInput.value?.focus()
}
const filterStatus = ref('')
const filterPriority = ref('')
const filterAssignee = ref('')
const timeScales = [
  { key: 'day' as const, label: '日' },
  { key: 'week' as const, label: '周' },
  { key: 'month' as const, label: '月' },
  { key: 'quarter' as const, label: '季' },
]
const scaleLabel = computed(() => timeScales.find((scale) => scale.key === timeScale.value)?.label)

// 任务-人维度统计
const memberTaskCount = computed(() => {
  const tasks = ganttStore.ganttData.tasks || []
  const memberMap = new Map<string, number>()

  tasks.forEach((t) => {
    const name = t.assigneeName || '未分配'
    const count = memberMap.get(name) || 0
    memberMap.set(name, count + 1)
  })

  const maxCount = Math.max(...Array.from(memberMap.values()), 1)
  const colors = ['#3370ff', '#10b981', '#f59e0b', '#ef4444', '#8b5cf6', '#ec4899']

  return Array.from(memberMap.entries())
    .map(([name, count], i) => ({
      name,
      count,
      percent: (count / maxCount) * 100,
      color: name === '未分配' ? '#6b7280' : colors[i % colors.length],
    }))
    .sort((a, b) => b.count - a.count)
})

const taskForm = ref({
  projectId: '',
  title: '',
  assigneeId: '',
  startDate: '',
  endDate: '',
  priority: 'MEDIUM',
  description: '',
})

// 新建任务时自动设置负责人为当前用户，项目默认选用当前可编辑项目或第一个可编辑项目
function openCreateTask() {
  if (!canCreateTask.value) return
  const defaultProjectId =
    projectStore.currentProjectId &&
    authStore.canEditProjectById(projectStore.currentProjectId, projectStore.currentProjectId)
      ? projectStore.currentProjectId
      : editableProjects.value[0]?.projectId || ''
  taskForm.value = {
    projectId: defaultProjectId,
    title: '',
    assigneeId: authStore.memberId || '',
    startDate: '',
    endDate: '',
    priority: 'MEDIUM',
    description: '',
  }
  showCreateTask.value = true
}

const visibleTasks = ref<any[]>([])
const legend = computed(() =>
  Object.entries({ TODO: '待处理', IN_PROGRESS: '进行中', DONE: '已完成', BLOCKED: '已阻塞' }).map(([key, name]) => ({
    key,
    name,
    count: visibleTasks.value.filter((t) => t.status === key).length,
  })),
)
let ready = false
// 窄屏（详情全宽断点以下）首次渲染把「今天」滚进视野，左侧留 30px 上下文；null 表示尚未应用。
let initialScroll: number | null = null
const NARROW_BREAKPOINT_PX = 599
const NARROW_TODAY_CONTEXT_PX = 30
function reload() {
  return Promise.all([
    taskStore.fetchTasks(projectStore.currentProjectId),
    ganttStore.fetchGanttData(projectStore.currentProjectId),
  ])
}
function renderData() {
  if (!ready) return
  const scroll = gantt.getScrollState()
  let { tasks, links } = ganttStore.ganttData

  // 快捷筛选
  const f = ganttStore.taskFilter
  if (f) {
    const todayStr = dayjs().format('YYYY-MM-DD')
    if (f === 'mine')
      tasks = tasks.filter((t: any) => t.assigneeId === authStore.memberId || t.assignee_id === authStore.memberId)
    else if (f === 'today') tasks = tasks.filter((t: any) => t.end_date === todayStr || t.endDate === todayStr)
    else if (f === 'blocked') tasks = tasks.filter((t: any) => t.status === 'BLOCKED')
    else if (f === 'owner')
      tasks = tasks.filter((t: any) => t.assigneeId === authStore.memberId || t.assignee_id === authStore.memberId)
  }

  // 高级筛选
  if (filterKeyword.value) {
    const kw = filterKeyword.value.toLowerCase()
    tasks = tasks.filter((t: any) => (t.text || t.title || '').toLowerCase().includes(kw))
  }
  if (filterStatus.value) {
    tasks = tasks.filter((t: any) => t.status === filterStatus.value)
  }
  if (filterPriority.value) {
    tasks = tasks.filter((t: any) => t.priority === filterPriority.value)
  }
  if (filterAssignee.value) {
    tasks = tasks.filter((t: any) => (t.assigneeId || t.assignee_id) === filterAssignee.value)
  }

  const today = new Date()
  let normalizedTasks = (tasks || [])
    .filter((t: any) => t.text && t.text.trim() && t.start_date)
    .map((t: any) => {
      let startDate: Date
      try {
        startDate = new Date(t.start_date + 'T00:00:00')
        if (isNaN(startDate.getTime())) startDate = today
      } catch {
        startDate = today
      }
      // 保留日期、优先级和状态供表格及筛选使用
      const { end_date, project_id, ...rest } = t as any
      let endDate: Date | undefined
      if (end_date) {
        try {
          endDate = new Date(end_date + 'T00:00:00')
          if (isNaN(endDate.getTime())) endDate = undefined
        } catch {
          endDate = undefined
        }
      }
      return {
        ...rest,
        projectId: project_id || rest.projectId,
        id: t.id || String(Math.random()),
        text: t.text || '(无标题)',
        start_date: startDate,
        end_date: endDate, // 保留用于表格列显示
        duration: Number(t.duration) || 1,
        progress: t.progress ?? 0,
        parent: t.parent ?? 0,
        open: true,
        assigneeName: t.assignee_name || t.assigneeName || '', // 后端返回 snake_case，转换为 camelCase 供 gantt 列使用
      }
    })

  // 按人维度：注入虚拟父任务（同 dhtmlx-gantt 免费版 tree 分组效果）
  if (ganttDim.value === 'member') {
    const memberGroups: Record<string, any[]> = Object.create(null)
    normalizedTasks.forEach((t: any) => {
      const key = t.assigneeName || '未分配'
      if (!memberGroups[key]) memberGroups[key] = []
      memberGroups[key].push(t)
    })
    const virtualParents: any[] = []
    const memberPrefix = '__member_'
    Object.entries(memberGroups).forEach(([name, groupTasks]) => {
      const pid = memberPrefix + name
      // 虚拟父任务的日期取该组最早开始和最晚结束
      const starts = groupTasks
        .map((t: any) => t.start_date as Date)
        .filter(Boolean)
        .sort((a, b) => a.getTime() - b.getTime())
      const ends = groupTasks
        .map((t: any) => t.end_date as Date)
        .filter(Boolean)
        .sort((a, b) => b.getTime() - a.getTime())
      virtualParents.push({
        id: pid,
        text: name,
        start_date: starts[0] || today,
        end_date: ends[0] || today,
        duration: 1,
        progress: 0,
        parent: 0,
        open: true,
        readonly: true,
        isVirtual: true,
        isGroup: true,
      })
      groupTasks.forEach((t: any) => {
        t.parent = pid
      })
    })
    normalizedTasks = [...virtualParents, ...normalizedTasks]
  }

  visibleTasks.value = normalizedTasks.filter((t: any) => !t.isVirtual)
  count.value = visibleTasks.value.length
  const ids = new Set(normalizedTasks.map((t: any) => t.id))
  const numericLinks = (links || [])
    .filter((link) => ids.has(link.source) && ids.has(link.target))
    .map((l: any) => ({
      ...l,
      type: { FS: 0, SS: 1, FF: 2, SF: 3 }[String(l.type)] ?? 0,
    }))

  ganttContainer.value!.classList.toggle('grouped', ganttDim.value === 'member')
  const focused = (document.activeElement as HTMLElement)?.dataset.task
  const collapsed = new Set<string>()
  gantt.eachTask((t: any) => {
    if (t.isVirtual && !t.$open) collapsed.add(t.id)
  })
  gantt.clearAll()
  gantt.parse({ data: normalizedTasks, links: numericLinks })
  for (const id of collapsed) if (gantt.isTaskExists(id)) gantt.close(id)
  // 窄屏首次进入时把「今天」带到视野内（左侧留少量上下文）；桌面初始视野不变。
  // 只在尚未应用初始定位时执行一次，之后（含筛选、缩放切换、重渲染）一律沿用当前滚动位置。
  if (initialScroll === null && ganttContainer.value!.clientWidth <= NARROW_BREAKPOINT_PX) {
    initialScroll = Math.max(0, gantt.posFromDate(new Date()) - NARROW_TODAY_CONTEXT_PX)
    gantt.scrollTo(initialScroll, scroll.y)
  } else {
    gantt.scrollTo(scroll.x, scroll.y)
  }
  if (focused)
    Array.from(ganttContainer.value!.querySelectorAll<HTMLElement>('[data-task]'))
      .find((el) => el.dataset.task === focused)
      ?.focus({ preventScroll: true })
}
function applyScale() {
  const day = { unit: 'day', step: 1, format: '%j' }
  const month = { unit: 'month', step: 1, format: '%Y 年 %n 月' }
  gantt.config.scales = {
    day: [{ ...day, format: '%n/%j' }],
    week: [
      { unit: 'week', step: 1, format: (d: Date) => dayjs(d).format('M 月') + ' · 第' + gantt.date.getWeek(d) + '周' },
      day,
    ],
    month: [month, { unit: 'week', step: 1, format: '%n/%j' }],
    quarter: [
      { unit: 'quarter', step: 1, format: (d: Date) => d.getFullYear() + ' 年 Q' + (1 + Math.floor(d.getMonth() / 3)) },
      { unit: 'month', step: 1, format: '%n 月' },
    ],
  }[timeScale.value]
  gantt.config.min_column_width = { day: 74, week: 38, month: 65, quarter: 92 }[timeScale.value]
  if (ready) gantt.render()
}
function escapeText(value: string) {
  const span = document.createElement('span')
  span.textContent = value
  return span.innerHTML.replaceAll('"', '&quot;')
}
// 浏览器在键盘聚焦时会单独滚动左侧网格，须与时间轴共享同一纵坐标。
function followRow(e: FocusEvent) {
  const grid = (e.target as HTMLElement).closest('.gantt_grid_data')
  if (!grid || !ready) return
  const state = gantt.getScrollState()
  if (Math.abs(state.y - grid.scrollTop) > 1) gantt.scrollTo(state.x, grid.scrollTop)
}
function scrollTimeline(e: WheelEvent) {
  if (!ready || e.ctrlKey || e.metaKey) return
  const dx = e.shiftKey && !e.deltaX ? e.deltaY : e.deltaX
  if (!dx || (!e.shiftKey && Math.abs(dx) < Math.abs(e.deltaY))) return
  const { x, y } = gantt.getScrollState()
  e.preventDefault()
  e.stopPropagation()
  gantt.scrollTo(x + dx * (e.deltaMode === 1 ? 18 : 1), y)
}
let width = 0
function projectsName(id: string) {
  return escapeText(projectStore.projects.find((p) => p.projectId === id)?.name || '')
}
function layout() {
  const w = ganttContainer.value?.clientWidth || 0
  if (!w || w === width) return
  width = w
  gantt.config.row_height = w < 520 ? 64 : 48
  const scroll = ready ? gantt.getScrollState() : null
  const columns: any[] = [
    {
      name: 'text',
      label: '任务名称',
      tree: true,
      width: w < 500 ? 148 : w < 760 ? 198 : 236,
      template: (t: any) => {
        if (t.isVirtual) return escapeText(t.text)
        const dates = [dayjs(t.start_date).format('YYYY-MM-DD'), dayjs(t.end_date).format('YYYY-MM-DD')].join(' – ')
        const title = escapeText(t.text)
        const project = projectsName(t.projectId)
        const expanded = String(t.id) === selected.value && !!document.getElementById('task-detail')
        // 任务名下的紧凑副行：同一年内 MM-DD – MM-DD · N 天，跨年补全年份；窄窗（<600px）由样式隐藏。
        const subText = formatGanttSubrow(t.start_date, t.end_date, t.duration)
        const sub = `<span class="task-sub">${subText}</span>`
        return `<button class="task-name" aria-expanded="${expanded}" data-task="${escapeText(String(t.id))}" title="${title} · ${project} · ${dates} · ${t.duration} 天" aria-pressed="${String(t.id) === selected.value}"><span class="task-main"><i class="${escapeText(t.status || 'TODO')}"></i><span class="task-label">${title}</span></span>${sub}</button>`
      },
    },
  ]
  if (w >= 610)
    columns.push({
      name: 'assigneeName',
      label: '负责人',
      width: 86,
      template: (t: any) => (t.isVirtual ? '' : escapeText(t.assigneeName || '未分配')),
    })
  if (w >= 1000 && projectStore.currentProjectId)
    columns.push({
      name: 'end_date',
      label: '截止日期',
      width: 88,
      align: 'center',
      template: (t: any) => (t.isVirtual ? '' : dayjs(t.end_date).format('MM-DD')),
    })
  if (w >= 820)
    columns.push({
      name: 'progress',
      label: '进度',
      width: 58,
      align: 'center',
      template: (t: any) => (t.isVirtual ? '' : Math.round(t.progress * 100) + '%'),
    })
  if (w >= 1020 && !projectStore.currentProjectId)
    columns.push({
      name: 'project',
      label: '项目',
      width: 120,
      template: (t: any) => escapeText(projectStore.projects.find((p) => p.projectId === t.projectId)?.name || ''),
    })
  ganttContainer.value!.classList.toggle('compact-grid', w < 520)
  ganttContainer.value!.classList.toggle('grouped', ganttDim.value === 'member')
  gantt.config.columns = columns
  gantt.config.grid_width = columns.reduce((n, c) => n + c.width, 0)
  if (scroll) {
    gantt.render()
    gantt.scrollTo(scroll.x, scroll.y)
  }
}
const observer = new ResizeObserver(layout)
const events: string[] = []
function listen(name: string, fn: (...args: any[]) => unknown) {
  events.push(gantt.attachEvent(name, fn))
}
let dragStart = '',
  lastDrag = 0
const signature = (t: any) => [+t.start_date, +t.end_date, t.progress].join(',')
function open(id: string, e: MouseEvent) {
  if (
    Date.now() - lastDrag < 180 ||
    (e.target as Element)?.closest('.gantt_tree_icon,.gantt_link_control') ||
    gantt.getTask(id).isVirtual
  )
    return true
  if ((e.target as Element)?.closest('.gantt_task_line')) {
    Array.from(ganttContainer.value!.querySelectorAll<HTMLElement>('[data-task]'))
      .find((el) => el.dataset.task === String(id))
      ?.focus({ preventScroll: true })
  }
  openDetail(id, true)
  return false
}
// AI 助手里的「去甘特图排程」通过该事件打开原有排程弹窗，与工具栏按钮一致。
function openSmartScheduleFromAssistant() {
  if (isAdmin.value) showSmartSchedule.value = true
}
onMounted(() => {
  window.addEventListener('cmd-smart-schedule', openSmartScheduleFromAssistant)
  Object.assign(gantt.config, {
    row_height: 48,
    bar_height: 24,
    scale_height: 50,
    date_format: '%Y-%m-%d',
    fit_tasks: true,
    initial_scroll: false,
    readonly: viewer.value,
    details_on_dblclick: false,
    dblclick_create: false,
    drag_progress: true,
    drag_move: true,
    drag_links: allowManageLinks.value,
    drag_resize: true,
    open_tree_initially: true,
    show_progress: true,
    smart_rendering: false,
  })
  gantt.templates.task_class = (_: Date, __: Date, t: any) =>
    t.isVirtual ? 'group-bar' : 'bar-' + escapeText(t.status || 'TODO')
  gantt.templates.task_text = (_: Date, __: Date, t: any) => (t.isVirtual ? '' : escapeText(t.text))
  gantt.templates.timeline_cell_class = (_: any, d: Date) =>
    dayjs(d).isSame(dayjs(), 'day')
      ? 'today'
      : [0, 6].includes(d.getDay()) && ['day', 'week'].includes(timeScale.value)
        ? 'weekend'
        : ''
  gantt.templates.grid_row_class = (_: Date, __: Date, t: any) => (String(t.id) === selected.value ? 'picked' : '')
  applyScale()
  layout()
  gantt.init(ganttContainer.value!)
  ready = true
  observer.observe(ganttContainer.value!)
  // 甘特图还会在内部观察到容器宽度变化后重绘第二次
  let focusedId: string | undefined
  listen('onBeforeGanttRender', () => {
    focusedId = (document.activeElement as HTMLElement)?.dataset.task
    return true
  })
  listen('onGanttRender', () => {
    if (focusedId)
      Array.from(ganttContainer.value!.querySelectorAll<HTMLElement>('[data-task]'))
        .find((el) => el.dataset.task === focusedId)
        ?.focus({ preventScroll: true })
  })
  listen('onTaskClick', open)
  listen('onTaskDblClick', () => false)
  listen('onBeforeTaskDrag', (id: string) => {
    const task = gantt.getTask(id)
    if (!task || task.isVirtual) return false
    if (!authStore.canEditProjectById(task.projectId || projectStore.currentProjectId, projectStore.currentProjectId)) {
      return false
    }
    dragStart = signature(task)
    return true
  })
  listen('onAfterTaskDrag', async (id: string) => {
    const t = gantt.getTask(id)
    if (signature(t) === dragStart) return
    lastDrag = Date.now()
    try {
      await taskApi.update(id, {
        startDate: dayjs(t.start_date).format('YYYY-MM-DD'),
        endDate: dayjs(t.end_date).format('YYYY-MM-DD'),
        progress: Math.round(t.progress * 100),
      })
      ElMessage.success('排期已保存')
    } catch (e: any) {
      if (!isHandledApiError(e)) ElMessage.error(e?.message || '排期保存失败')
    }
    reload()
  })
  listen('onBeforeLinkAdd', () => allowManageLinks.value)
  listen('onLinkDblClick', () => allowManageLinks.value)
  listen('onBeforeLinkDelete', () => allowManageLinks.value)
  listen('onAfterLinkAdd', async (_: string, l: any) => {
    if (!allowManageLinks.value) {
      reload()
      return
    }
    try {
      await taskApi.dependencies.add(l.target, l.source, ['FS', 'SS', 'FF', 'SF'][Number(l.type)] || 'FS')
    } catch (e: any) {
      if (!isHandledApiError(e)) ElMessage.error(e?.message || '添加依赖失败')
      reload()
    }
  })
  listen('onAfterLinkDelete', async (_: string, l: any) => {
    if (!allowManageLinks.value) {
      reload()
      return
    }
    if (!l?.target || !l?.source) return
    try {
      await taskApi.dependencies.remove(String(l.target), String(l.source))
    } catch (e: any) {
      if (!isHandledApiError(e)) ElMessage.error(e?.message || '删除依赖失败')
      reload()
    }
  })
  ganttStore.fetchGanttData(projectStore.currentProjectId)
})
watch(
  [
    filterKeyword,
    filterStatus,
    filterPriority,
    filterAssignee,
    ganttDim,
    () => ganttStore.taskFilter,
    () => ganttStore.ganttData,
  ],
  renderData,
)
watch(timeScale, applyScale)
watch(viewer, (v) => {
  gantt.config.readonly = v
  if (ready) gantt.render()
})
watch(allowManageLinks, (v) => {
  gantt.config.drag_links = v
  if (ready) gantt.render()
})
watch(selected, (id) => {
  ganttContainer.value?.querySelectorAll<HTMLElement>('[data-task]').forEach((el) => {
    const picked = el.dataset.task === id
    el.closest('.gantt_row')?.classList.toggle('picked', picked)
    el.setAttribute('aria-pressed', String(picked))
  })
})
watch(
  () => projectStore.currentProjectId,
  (pid) => {
    width = 0
    layout()
    ganttStore.ganttData = { tasks: [], links: [], milestones: [] }
    ganttStore.fetchGanttData(pid)
  },
)
onBeforeUnmount(() => {
  window.removeEventListener('cmd-smart-schedule', openSmartScheduleFromAssistant)
  observer.disconnect()
  events.forEach((id) => gantt.detachEvent(id))
  ready = false
  gantt.clearAll()
})
async function handleCreateTask() {
  if (!taskForm.value.title.trim()) return ElMessage.warning('请输入任务名称')
  if (!taskForm.value.projectId) return ElMessage.warning('请选择项目')
  if (taskForm.value.startDate && taskForm.value.endDate && taskForm.value.startDate > taskForm.value.endDate)
    return ElMessage.warning('截止日期不能早于开始日期')
  creating.value = true

  try {
    const created = await taskApi.create({
      projectId: taskForm.value.projectId,
      title: taskForm.value.title,
      assigneeId: authStore.memberId || undefined,
      startDate: taskForm.value.startDate || dayjs().format('YYYY-MM-DD'),
      endDate:
        taskForm.value.endDate ||
        dayjs(taskForm.value.startDate || undefined)
          .add(1, 'day')
          .format('YYYY-MM-DD'),
      priority: taskForm.value.priority,
      description: taskForm.value.description,
      status: 'TODO',
      progress: 0,
    })
    showCreateTask.value = false
    taskForm.value = {
      projectId: projectStore.currentProjectId || '',
      title: '',
      assigneeId: authStore.memberId || '',
      startDate: '',
      endDate: '',
      priority: 'MEDIUM',
      description: '',
    }
    const id = created.data?.taskId
    const filtered = filtering.value || filterKeyword.value
    await reload()
    if (!ready) return
    const row = Array.from(ganttContainer.value!.querySelectorAll<HTMLElement>('[data-task]')).find(
      (el) => el.dataset.task === id,
    )
    if (row) {
      selected.value = id
      gantt.showTask(id)
      row.focus({ preventScroll: true })
    }
    ElMessage.success(!row && filtered ? '已创建任务，当前筛选可能隐藏新任务' : '任务已创建')
  } catch (e: any) {
    if (!isHandledApiError(e)) ElMessage.error(e.message || '创建任务失败')
  } finally {
    creating.value = false
  }
}

const filterToggle = ref<HTMLButtonElement>()
async function clearFilters() {
  ganttStore.setTaskFilter('')
  filterStatus.value = ''
  filterPriority.value = ''
  filterAssignee.value = ''
  await nextTick()
  filterToggle.value?.focus()
}
</script>
