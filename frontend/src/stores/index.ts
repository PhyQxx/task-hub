export { useAuthStore } from './auth'
export { useAiAssistantStore } from './aiAssistant'
export type {
  AiCapability,
  AiCapabilityInfo,
  AiCard,
  AiCardDraft,
  AiCardEstimate,
  AiCardRisk,
  AiCardWorklog,
  AiChat,
  AiMessage,
  AiMode,
  AiSuggestion,
} from './aiAssistant'
import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import type { Project, Task, Member, WorkLog, GanttDataVO } from '@/types'
import { projectApi, taskApi, ganttApi, memberApi, workLogApi } from '@/api'

export const useProjectStore = defineStore('project', () => {
  const projects = ref<Project[]>([])
  let initialized = false
  const currentProjectId = ref<string>('')
  const currentProject = computed(() => projects.value.find((p) => p.projectId === currentProjectId.value))

  async function fetchProjects() {
    const res = await projectApi.list()
    projects.value = (res.data || []).map((p: any) => ({
      ...p,
      projectId: p.project_id || p.projectId || p.id,
    }))
    if (currentProjectId.value && !currentProject.value) currentProjectId.value = projects.value[0]?.projectId || ''
    if (projects.value.length && !currentProjectId.value && !initialized) {
      currentProjectId.value = projects.value[0].projectId
    }
    initialized = true
  }

  async function selectProject(id: string) {
    currentProjectId.value = id
  }

  async function deleteProject(id: string) {
    await projectApi.delete(id)
    projects.value = projects.value.filter((p) => p.projectId !== id)
    if (currentProjectId.value === id) {
      currentProjectId.value = projects.value[0]?.projectId || ''
    }
  }

  async function updateProject(id: string, data: Partial<Project>) {
    const res = await projectApi.update(id, data)
    const updated = res.data as any
    if (updated) {
      // 保证新对象有 projectId 字段
      const normalized: Project = {
        ...updated,
        projectId: updated.project_id || updated.projectId || updated.id,
      } as Project
      const idx = projects.value.findIndex((p) => p.projectId === id)
      if (idx !== -1) projects.value[idx] = normalized
    }
  }

  function reset() {
    projects.value = []
    currentProjectId.value = ''
    initialized = false
  }

  return { projects, currentProjectId, currentProject, fetchProjects, selectProject, deleteProject, updateProject, reset }
})

export const useTaskStore = defineStore('task', () => {
  const tasks = ref<Task[]>([])
  const loading = ref(false)

  let latest = 0
  const error = ref('')
  async function fetchTasks(projectId: string) {
    const request = ++latest
    loading.value = true
    error.value = ''
    try {
      const res = await (projectId ? taskApi.list(projectId) : taskApi.listAll())
      if (request === latest) tasks.value = res.data || []
    } catch {
      if (request === latest) error.value = '任务加载失败'
    } finally {
      if (request === latest) loading.value = false
    }
  }

  async function createTask(data: Partial<Task>) {
    const res = await taskApi.create(data)
    tasks.value.push(res.data)
    return res.data
  }

  async function updateTask(taskId: string, data: Partial<Task>) {
    const res = await taskApi.update(taskId, data)
    const idx = tasks.value.findIndex((t) => t.id === taskId)
    if (idx !== -1) tasks.value[idx] = res.data
    return res.data
  }

  async function deleteTask(taskId: string) {
    await taskApi.delete(taskId)
    tasks.value = tasks.value.filter((t) => t.id !== taskId)
  }

  const todoTasks = computed(() => tasks.value.filter((t) => t.status === 'TODO'))
  const inProgressTasks = computed(() => tasks.value.filter((t) => t.status === 'IN_PROGRESS'))
  const blockedTasks = computed(() => tasks.value.filter((t) => t.status === 'BLOCKED'))
  const doneTasks = computed(() => tasks.value.filter((t) => t.status === 'DONE'))

  function reset() {
    latest++
    tasks.value = []
    loading.value = false
    error.value = ''
  }

  return {
    tasks,
    loading,
    error,
    todoTasks,
    inProgressTasks,
    blockedTasks,
    doneTasks,
    fetchTasks,
    createTask,
    updateTask,
    deleteTask,
    reset,
  }
})

export const useGanttStore = defineStore('gantt', () => {
  const ganttData = ref<GanttDataVO>({ tasks: [], links: [], milestones: [] })
  const loading = ref(false)
  // 快捷筛选：mine | today | blocked | owner | ''（全部）
  const taskFilter = ref<string>('')

  let latest = 0
  const error = ref('')
  async function fetchGanttData(projectId: string) {
    const request = ++latest
    error.value = ''
    loading.value = true
    try {
      const res = await ganttApi.getData(projectId)
      if (request !== latest) return
      // 兼容两种响应结构，后端返回 snake_case，转为驼峰以匹配前端类型
      const d = res.data ?? {}
      const rawTasks = d.data || d.tasks || []
      const tasks = rawTasks.map((t: any) => ({
        ...t,
        assigneeName: t.assignee_name || t.assigneeName || '',
      }))
      ganttData.value = {
        tasks,
        links: d.links || [],
        milestones: d.milestones || [],
      }
    } catch {
      if (request === latest) error.value = '时间轴加载失败'
    } finally {
      if (request === latest) loading.value = false
    }
  }

  function setTaskFilter(f: string) {
    taskFilter.value = f
  }

  function reset() {
    latest++
    ganttData.value = { tasks: [], links: [], milestones: [] }
    loading.value = false
    error.value = ''
    taskFilter.value = ''
  }

  return { ganttData, error, loading, taskFilter, fetchGanttData, setTaskFilter, reset }
})

export const useMemberStore = defineStore('member', () => {
  const members = ref<Member[]>([])
  const roles = ref<string[]>([])

  async function fetchMembers() {
    const res = await memberApi.list()
    members.value = res.data || []
  }

  async function fetchRoles() {
    const res = await memberApi.roles()
    roles.value = res.data || []
  }

  function reset() {
    members.value = []
    roles.value = []
  }

  return { members, roles, fetchMembers, fetchRoles, reset }
})

export const useWorkLogStore = defineStore('worklog', () => {
  const logs = ref<WorkLog[]>([])
  const loading = ref(false)

  async function fetchLogs(taskId: string) {
    loading.value = true
    try {
      const res = taskId ? await workLogApi.listByTask(taskId) : await workLogApi.list()
      logs.value = res.data || []
    } finally {
      loading.value = false
    }
  }

  async function createLog(data: Partial<WorkLog>) {
    const res = await workLogApi.create(data)
    logs.value.unshift(res.data)
    return res.data
  }

  async function updateLog(id: string, data: Partial<WorkLog>) {
    const res = await workLogApi.update(id, data)
    const idx = logs.value.findIndex((l) => l.id === id)
    if (idx !== -1) logs.value[idx] = res.data
    return res.data
  }

  return { logs, loading, fetchLogs, createLog, updateLog }
})

export interface TaskNoticeTarget {
  taskId: string
  projectId: string
}

interface NotificationContent {
  type: string
  title: string
  message: string
  projectId?: string
  task?: TaskNoticeTarget
}

// 通知 store
export const useNotificationStore = defineStore('notification', () => {
  const notifications = ref<Array<NotificationContent & { id: string; time: string; read: boolean }>>([])
  const unreadCount = computed(() => notifications.value.filter((n) => !n.read).length)
  let sequence = 0

  function addNotification(data: NotificationContent) {
    const id = String(++sequence)
    notifications.value.unshift({
      id,
      ...data,
      time: new Date().toLocaleString('zh-CN'),
      read: false,
    })
    if (notifications.value.length > 50) notifications.value = notifications.value.slice(0, 50)
    return id
  }

  function updateTaskMessage(id: string, message: string) {
    const notice = notifications.value.find((n) => n.id === id)
    if (notice?.task) notice.message = message
  }

  function invalidateTask(taskId: string, projectId: string) {
    for (const notice of notifications.value) {
      if (notice.task?.taskId === taskId && notice.task.projectId === projectId) notice.task = undefined
    }
  }

  function markAsRead(id: string) {
    const n = notifications.value.find((n) => n.id === id)
    if (n) n.read = true
  }

  function markAllAsRead() {
    notifications.value.forEach((n) => (n.read = true))
  }

  function clearAll() {
    notifications.value = []
  }

  return { notifications, unreadCount, addNotification, updateTaskMessage, invalidateTask, markAsRead, markAllAsRead, clearAll }
})

export const useUIStore = defineStore('ui', () => {
  const theme = ref<'light' | 'dark' | 'auto'>((localStorage.getItem('theme') as any) || 'auto')

  function toggleTheme() {
    if (theme.value === 'light') theme.value = 'dark'
    else if (theme.value === 'dark') theme.value = 'auto'
    else theme.value = 'light'
    applyTheme()
  }

  function applyTheme() {
    localStorage.setItem('theme', theme.value)
    const effectiveTheme =
      theme.value === 'auto'
        ? window.matchMedia('(prefers-color-scheme: dark)').matches
          ? 'dark'
          : 'light'
        : theme.value

    document.documentElement.classList.toggle('dark', effectiveTheme === 'dark')
    if (effectiveTheme === 'dark') {
      document.documentElement.setAttribute('data-theme', 'dark')
    } else {
      document.documentElement.removeAttribute('data-theme')
    }
  }

  // Listen for system theme changes
  window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', () => {
    if (theme.value === 'auto') applyTheme()
  })

  return { theme, toggleTheme, applyTheme }
})
