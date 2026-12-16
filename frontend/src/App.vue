<template>
  <LoginView v-if="!authStore.isLoggedIn" />
  <div v-else class="app-layout">
    <Navigation v-if="!narrow && !collapsed" @close="toggleNav" @edit="editProject" @choose="selectProject" />
    <el-drawer
      v-model="mobileNav"
      direction="ltr"
      size="min(264px, 100vw - 48px)"
      :with-header="false"
      class="nav-drawer"
      title="导航"
    >
      <Navigation
        @close="mobileNav = false"
        @navigate="mobileNav = false"
        @edit="editProject"
        @choose="selectProject"
      />
    </el-drawer>
    <main class="main" @keydown="moveFocus">
      <header class="toolbar">
        <button v-if="collapsed || narrow" class="icon-btn" aria-label="打开导航" title="打开导航" @click="toggleNav">
          <HubIcon name="sidebar" :size="19" />
        </button>
        <div class="view-heading">
          <h1 id="page-title" tabindex="-1">
            {{ pages.find((p) => p.path === route.path)?.label }}
          </h1>
          <span
            v-if="!route.path.startsWith('/admin') && route.name !== 'member'"
            class="context"
            :title="projectStore.currentProject?.name"
          >{{ projectStore.currentProject?.name || '所有项目' }}</span>
        </div>
        <div id="tools" />
        <button class="icon-btn" aria-label="命令面板" title="命令面板 ⌘ K" @click="palette?.open()">
          <HubIcon name="command" /><kbd>K</kbd>
        </button>
      </header>
      <div v-if="!ready" class="empty-state" role="status">
        <template v-if="failed">
          工作区加载失败<button class="btn" @click="initialize">
            重试
          </button>
        </template>
        <span v-else>正在加载工作区…</span>
      </div>
      <template v-else>
        <div v-if="taskStore.error && !route.path.startsWith('/admin')" class="alert" role="alert">
          {{ taskStore.error }} <button @click="onTaskUpdated">
            重试
          </button>
        </div>
        <router-view />
      </template>
    </main>
    <CommandPalette ref="palette" :readonly="viewer" @refresh="refresh" />
    <TaskDetailDrawer
      ref="inspector"
      v-model:visible="showDrawer"
      :source="pages.find((p) => p.path === route.path)?.label"
      :manual="manual"
      :task-id="selectedTaskId"
      @updated="onTaskUpdated"
      @deleted="onTaskUpdated"
    />

    <el-dialog
      v-model="showCreateTask"
      :close-on-press-escape="!busy"
      :show-close="!busy"
      title="新建任务"
      width="520px"
      :close-on-click-modal="false"
      @opened="taskTitle?.focus()"
    >
      <div class="modal-field">
        <label class="form-label" for="field-所属项目">所属项目</label>
        <select id="field-所属项目" v-model="taskForm.projectId" class="form-input">
          <option v-for="p in editableProjects" :key="p.projectId" :value="p.projectId">
            {{ p.name }}
          </option>
        </select>
      </div>
      <div class="modal-field">
        <label class="form-label" for="field-任务名称">任务名称</label>
        <input
          id="field-任务名称"
          ref="taskTitle"
          v-model="taskForm.title"
          class="form-input"
          placeholder="请输入任务名称"
        >
      </div>
      <div class="form-row">
        <div class="modal-field">
          <label class="form-label" for="field-负责人">负责人</label>
          <select id="field-负责人" v-model="taskForm.assigneeId" class="form-input">
            <option value="">
              未分配
            </option>
            <option v-for="m in memberStore.members" :key="m.memberId" :value="m.memberId">
              {{ m.nickname }}
            </option>
          </select>
        </div>
        <div class="modal-field">
          <label class="form-label" for="field-优先级">优先级</label>
          <select id="field-优先级" v-model="taskForm.priority" class="form-input">
            <option value="LOW">
              低
            </option>
            <option value="MEDIUM">
              中
            </option>
            <option value="HIGH">
              高
            </option>
            <option value="URGENT">
              紧急
            </option>
          </select>
        </div>
      </div>
      <div class="form-row-3">
        <div class="modal-field">
          <label class="form-label" for="field-开始日期">开始日期</label>
          <input id="field-开始日期" v-model="taskForm.startDate" class="form-input" type="date" @change="setEnd">
        </div>
        <div class="modal-field">
          <label class="form-label" for="field-工期（天）">工期（天）</label>
          <input
            id="field-工期（天）"
            v-model="taskForm.days"
            class="form-input"
            type="number"
            min="1"
            @change="setEnd"
          >
        </div>
        <div class="modal-field">
          <label class="form-label" for="field-截止日期">截止日期</label>
          <input id="field-截止日期" v-model="taskForm.endDate" class="form-input" type="date">
        </div>
      </div>
      <div class="modal-field">
        <label class="form-label" for="field-描述">描述</label>
        <textarea
          id="field-描述"
          v-model="taskForm.description"
          class="form-textarea"
          style="height: 80px"
          placeholder="补充任务详情..."
        />
      </div>
      <div class="modal-actions">
        <button :disabled="busy" class="btn btn-ghost" @click="showCreateTask = false">
          取消
        </button>
        <button :disabled="busy" class="btn btn-primary" @click="handleCreateTask">
          创建任务
        </button>
      </div>
    </el-dialog>

    <el-dialog
      v-model="showCreateProject"
      :close-on-press-escape="!busy"
      :show-close="!busy"
      :title="editingProject ? '编辑项目' : '新建项目'"
      width="420px"
      :close-on-click-modal="false"
      @opened="projectTitle?.focus()"
    >
      <div class="modal-field">
        <label class="form-label" for="field-项目名称">项目名称</label>
        <input
          id="field-项目名称"
          ref="projectTitle"
          v-model="projectForm.name"
          class="form-input"
          placeholder="请输入项目名称"
        >
      </div>
      <div class="modal-field">
        <label class="form-label" for="project-desc">描述</label>
        <textarea
          id="project-desc"
          v-model="projectForm.description"
          class="form-textarea"
          style="height: 80px"
          placeholder="项目描述..."
        />
      </div>
      <div class="modal-actions">
        <button
          v-if="editingProject && isAdmin"
          :disabled="busy"
          class="btn btn-danger"
          style="margin-right: auto"
          @click="handleDeleteProject"
        >
          删除项目
        </button>
        <button :disabled="busy" class="btn btn-ghost" @click="closeProjectModal">
          取消
        </button>
        <button
          :disabled="busy"
          class="btn btn-primary"
          @click="editingProject ? handleUpdateProject() : handleCreateProject()"
        >
          {{ editingProject ? '保存修改' : '立即创建' }}
        </button>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { confirmRemoval } from '@/composables/confirmRemoval'
import { ref, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import {
  useProjectStore,
  useMemberStore,
  useAuthStore,
  useTaskStore,
  useGanttStore,
  useNotificationStore,
  useUIStore,
} from '@/stores'
import { projectApi, permissionApi } from '@/api'
import { isHandledApiError } from '@/api/sessionGuard'
import { canCreateTaskInScope, getEditableProjects } from '@/utils/permissions'
import { ElMessage } from 'element-plus'
import { useWebSocket } from '@/composables/useWebSocket'
import LoginView from '@/views/LoginView.vue'
import Navigation from '@/components/Navigation.vue'
import { pages } from './navigation'
import { selected, resetSelection, moveFocus } from '@/composables/useTaskSelection'
import dayjs from 'dayjs'
import CommandPalette from '@/components/CommandPalette.vue'
import TaskDetailDrawer from '@/components/TaskDetailDrawer.vue'

const router = useRouter()
const route = useRoute()
const projectStore = useProjectStore()
const memberStore = useMemberStore()
const authStore = useAuthStore()
const taskStore = useTaskStore()
const ganttStore = useGanttStore()
const notificationStore = useNotificationStore()
const uiStore = useUIStore()
const { connect: wsConnect, disconnect: wsDisconnect } = useWebSocket()

const showDrawer = ref(false)
const manual = ref(false)
resetSelection()
const selectedTaskId = ref<string | null>(null)

const taskTitle = ref<HTMLInputElement>()
const projectTitle = ref<HTMLInputElement>()
const showCreateTask = ref(false)
const showCreateProject = ref(false)
const editingProject = ref<any>(null)

function refresh() {
  if (inspector.value?.canLeave()) window.location.reload()
}
function onTaskUpdated() {
  taskStore.fetchTasks(projectStore.currentProjectId)
  if (route.name === 'gantt') ganttStore.fetchGanttData(projectStore.currentProjectId)
  window.dispatchEvent(new Event('task-updated'))
}

function handleGlobalEvents(e: any) {
  if (e.type === 'cmd-new-task') {
    if (!canCreateTask.value) return ElMessage.warning('无权限新建任务')
    const defaultProjectId =
      projectStore.currentProjectId &&
      authStore.canEditProjectById(projectStore.currentProjectId, projectStore.currentProjectId)
        ? projectStore.currentProjectId
        : editableProjects.value[0]?.projectId || ''
    if (!defaultProjectId) return ElMessage.warning('请先选择项目')
    taskForm.value = {
      projectId: defaultProjectId,
      title: '',
      assigneeId: '',
      priority: 'MEDIUM',
      startDate: '',
      days: 5,
      endDate: '',
      description: '',
    }
    showCreateTask.value = true
  } else if (e.type === 'cmd-open-task') {
    if (showDrawer.value && selectedTaskId.value === e.detail.taskId) {
      if (document.activeElement?.matches(':focus-visible'))
        document.querySelector<HTMLElement>('#task-detail strong')?.focus()
      return
    }
    if (!inspector.value?.canLeave()) return
    manual.value = !!e.detail.manual
    selected.value = e.detail.taskId
    selectedTaskId.value = e.detail.taskId
    showDrawer.value = true
  }
}

const isAdmin = computed(() => authStore.role === 'admin')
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
const taskForm = ref({
  projectId: '',
  title: '',
  assigneeId: '',
  priority: 'MEDIUM',
  startDate: '',
  days: 5,
  endDate: '',
  description: '',
})

const projectForm = ref({ name: '', description: '' })

async function fetchAllProjectRoles() {
  if (!authStore.isLoggedIn) return
  if (isAdmin.value) {
    authStore.setProjectRoles({})
    authStore.setProjectRole(projectStore.currentProjectId ? 'owner' : '')
    return
  }
  const list = projectStore.projects
  const entries = await Promise.all(
    list.map(async (p) => {
      try {
        const res = await permissionApi.getMyRole(p.projectId)
        return [p.projectId, res.code === 0 ? res.data || 'none' : 'none'] as const
      } catch {
        return [p.projectId, 'none'] as const
      }
    }),
  )
  if (!authStore.isLoggedIn) return
  const rolesMap: Record<string, string> = {}
  for (const [pid, role] of entries) {
    rolesMap[pid] = role
  }
  authStore.setProjectRoles(rolesMap)
  const currentPid = projectStore.currentProjectId
  authStore.setProjectRole(currentPid ? rolesMap[currentPid] || 'none' : '')
}

async function fetchProjectRole(projectId: string) {
  if (!projectId) {
    authStore.setProjectRole('')
    return
  }
  if (isAdmin.value) {
    authStore.setProjectRole('owner', projectId)
    return
  }
  const cached = authStore.projectRoles[projectId]
  authStore.setProjectRole(cached || '')
  try {
    const res = await permissionApi.getMyRole(projectId)
    if (projectStore.currentProjectId === projectId && res.code === 0) {
      authStore.setProjectRole(res.data || 'none', projectId)
    }
  } catch {
    if (projectStore.currentProjectId !== projectId) return
    authStore.setProjectRole('none', projectId)
  }
}

function selectProject(id: string) {
  mobileNav.value = false
  if (!inspector.value?.canLeave()) return
  showDrawer.value = false
  projectStore.selectProject(id)
  if (route.path.startsWith('/admin')) router.push('/gantt')
}

function editProject(p: any) {
  mobileNav.value = false
  if (p) openEditProject(p)
  else openCreateProject()
}

function openCreateProject() {
  if (!isAdmin.value) return
  editingProject.value = null
  projectForm.value = { name: '', description: '' }
  showCreateProject.value = true
}

function openEditProject(p: any) {
  if (!isAdmin.value) return
  editingProject.value = p
  projectForm.value = { name: p.name || '', description: p.description || '' }
  showCreateProject.value = true
}

function closeProjectModal() {
  showCreateProject.value = false
  editingProject.value = null
  projectForm.value = { name: '', description: '' }
}

async function handleUpdateProject() {
  if (!editingProject.value || !projectForm.value.name.trim()) return ElMessage.warning('请输入项目名称')
  busy.value = true
  try {
    await projectStore.updateProject(editingProject.value.projectId, {
      name: projectForm.value.name,
      description: projectForm.value.description,
    })
    await projectStore.fetchProjects()
    window.dispatchEvent(new Event('projects-updated'))
    ElMessage.success('项目已更新')
    closeProjectModal()
  } catch (e) {
    if (!isHandledApiError(e)) ElMessage.error((e as Error)?.message || '更新失败')
  } finally {
    busy.value = false
  }
}

async function handleDeleteProject() {
  if (!editingProject.value || !isAdmin.value) return
  if (!(await confirmRemoval(`确认删除项目「${editingProject.value.name}」？`))) return
  busy.value = true
  try {
    await projectStore.deleteProject(editingProject.value.projectId)
    window.dispatchEvent(new Event('projects-updated'))
    ElMessage.success('已删除')
    closeProjectModal()
  } catch (e) {
    if (!isHandledApiError(e)) ElMessage.error((e as Error)?.message || '删除失败')
  } finally {
    busy.value = false
  }
}

async function handleCreateTask() {
  if (!taskForm.value.title.trim()) {
    ElMessage.warning('请输入任务名称')
    return
  }
  if (taskForm.value.startDate && taskForm.value.endDate && taskForm.value.startDate > taskForm.value.endDate)
    return ElMessage.warning('截止日期不能早于开始日期')
  const projectId = taskForm.value.projectId || projectStore.currentProjectId
  if (!projectId) {
    ElMessage.warning('请先选择项目')
    return
  }
  busy.value = true
  try {
    const { taskApi: ta } = await import('@/api')
    await ta.create({
      projectId,
      title: taskForm.value.title,
      assigneeId: taskForm.value.assigneeId || undefined,
      priority: taskForm.value.priority,
      startDate: taskForm.value.startDate || undefined,
      endDate: taskForm.value.endDate || undefined,
      description: taskForm.value.description,
    })
    ElMessage.success('任务创建成功')
    showCreateTask.value = false
    taskForm.value = {
      projectId: '',
      title: '',
      assigneeId: '',
      priority: 'MEDIUM',
      startDate: '',
      days: 5,
      endDate: '',
      description: '',
    }
    onTaskUpdated()
  } catch (e) {
    if (!isHandledApiError(e)) ElMessage.error((e as Error)?.message || '创建失败')
  } finally {
    busy.value = false
  }
}

async function handleCreateProject() {
  if (!isAdmin.value) return
  if (!projectForm.value.name) {
    ElMessage.warning('请输入项目名称')
    return
  }
  busy.value = true
  try {
    const created = await projectApi.create({
      name: projectForm.value.name,
      description: projectForm.value.description,
    })
    ElMessage.success('项目创建成功')
    showCreateProject.value = false
    projectForm.value = { name: '', description: '' }
    await projectStore.fetchProjects()
    if (!projectStore.currentProjectId && projectStore.projects.length === 1)
      projectStore.selectProject(created.data?.projectId || projectStore.projects[0].projectId)
    window.dispatchEvent(new Event('projects-updated'))
  } catch (e) {
    if (!isHandledApiError(e)) ElMessage.error((e as Error)?.message || '创建失败')
  } finally {
    busy.value = false
  }
}

const inspector = ref<InstanceType<typeof TaskDetailDrawer>>()
const palette = ref<InstanceType<typeof CommandPalette>>()
const viewer = computed(() => !canCreateTask.value)
const busy = ref(false)
const ready = ref(false)
const failed = ref(false)
const media = window.matchMedia('(max-width:879px)')
const narrow = ref(media.matches)
const mobileNav = ref(false)
const collapsed = ref(localStorage.getItem('sidebar') === 'closed')
function resize() {
  narrow.value = media.matches
  mobileNav.value = false
}
function toggleNav() {
  if (narrow.value) mobileNav.value = true
  else {
    collapsed.value = !collapsed.value
    localStorage.setItem('sidebar', collapsed.value ? 'closed' : 'open')
  }
}
function setEnd() {
  const { startDate, days } = taskForm.value
  if (startDate && days > 0)
    taskForm.value.endDate = dayjs(startDate)
      .add(days - 1, 'day')
      .format('YYYY-MM-DD')
}
let initializing = false
async function initialize() {
  if (initializing || !authStore.isLoggedIn) return
  initializing = true
  failed.value = false
  try {
    await Promise.all([projectStore.fetchProjects(), memberStore.fetchMembers()])
    if (!authStore.isLoggedIn) return
    await fetchAllProjectRoles()
    if (!authStore.isLoggedIn) return
    const pid = projectStore.currentProjectId
    taskStore.fetchTasks(pid)
    ready.value = true
    wsConnect()
  } catch {
    if (authStore.isLoggedIn) failed.value = true
  } finally {
    initializing = false
  }
}
function handleProjectsUpdated() {
  if (ready.value && authStore.isLoggedIn) {
    void fetchAllProjectRoles()
  }
}
watch(
  () => authStore.isLoggedIn,
  async (loggedIn) => {
    if (!loggedIn) {
      wsDisconnect()
      ready.value = false
      failed.value = false
      showDrawer.value = false
      showCreateTask.value = false
      showCreateProject.value = false
      selectedTaskId.value = null
      resetSelection()
      projectStore.reset()
      taskStore.reset()
      ganttStore.reset()
      memberStore.reset()
      notificationStore.clearAll()
      return
    }
    const ok = await authStore.fetchMe()
    if (ok && authStore.isLoggedIn) {
      await initialize()
    }
  },
)
watch(
  () => projectStore.currentProjectId,
  (pid) => {
    if (!ready.value) return
    taskStore.tasks = []
    fetchProjectRole(pid)
    taskStore.fetchTasks(pid)
  },
)
const removeGuard = router.beforeEach(() => {
  if (showDrawer.value && !inspector.value?.canLeave()) return false
  showDrawer.value = false
})
onMounted(async () => {
  uiStore.applyTheme()
  media.addEventListener('change', resize)
  window.addEventListener('cmd-new-task', handleGlobalEvents)
  window.addEventListener('cmd-open-task', handleGlobalEvents)
  window.addEventListener('projects-updated', handleProjectsUpdated)
  if (!authStore.isLoggedIn) return
  const ok = await authStore.fetchMe()
  if (ok && authStore.isLoggedIn) {
    await initialize()
  }
})
onBeforeUnmount(() => {
  removeGuard()
  wsDisconnect()
  media.removeEventListener('change', resize)
  window.removeEventListener('cmd-new-task', handleGlobalEvents)
  window.removeEventListener('cmd-open-task', handleGlobalEvents)
  window.removeEventListener('projects-updated', handleProjectsUpdated)
})
</script>
