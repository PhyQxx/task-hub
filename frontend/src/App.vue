<template>
  <LoginView v-if="!authStore.isLoggedIn" />
  <div v-else class="app-layout">
    <main class="main mac-workspace" @keydown="moveFocus">
      <header class="mac-titlebar">
        <div class="mac-brand">
          <span><HubIcon name="logo" :size="20" /></span><strong>任务舱</strong>
        </div>
        <div class="mac-breadcrumb" aria-label="当前页面">
          <span>{{ route.path.startsWith('/admin') ? '系统管理' : '工作区' }}</span
          ><span aria-hidden="true">›</span>
          <h1 id="page-title" tabindex="-1">{{ pages.find((p) => p.path === route.path)?.label }}</h1>
        </div>
        <div class="mac-utilities">
          <el-button class="icon-btn" aria-label="命令面板" title="命令面板 ⌘ K" @click="palette?.open()">
            <HubIcon name="search" /><kbd>⌘K</kbd>
          </el-button>
          <el-dropdown v-if="canDecompose || canAskProject" trigger="click">
            <el-button class="icon-btn" aria-label="项目 AI" title="项目 AI"><HubIcon name="magic" /></el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item v-if="canDecompose" @click="openAi('decompose')">自然语言建单</el-dropdown-item>
                <el-dropdown-item v-if="canAskProject" @click="openAi('copilot')">项目助手</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <NotificationBell />
          <el-button class="icon-btn" aria-label="切换外观" @click="uiStore.toggleTheme">
            <HubIcon :name="uiStore.theme" />
          </el-button>
          <el-dropdown trigger="click">
            <el-button class="icon-btn" aria-label="账号菜单">
              <el-avatar :size="24">{{ authStore.nickname?.slice(0, 1) }}</el-avatar>
            </el-button>
            <template #dropdown
              ><el-dropdown-menu
                ><el-dropdown-item @click="authStore.logout()">退出登录</el-dropdown-item></el-dropdown-menu
              ></template
            >
          </el-dropdown>
        </div>
      </header>
      <div class="mac-navigation">
        <nav aria-label="工作区视图">
          <router-link v-for="p in pages.slice(0, 6)" :key="p.path" :to="p.path"
            ><HubIcon :name="p.icon" />{{ p.label }}</router-link
          >
        </nav>
        <div class="mac-scope">
          <FilterSelect
            class="mac-project-select"
            :empty-values="[null, undefined]"
            label="切换项目"
            size="small"
            filterable
            :model-value="projectStore.currentProjectId"
            @update:model-value="selectProject"
          >
            <el-option label="全部项目" value="" />
            <el-option v-for="p in projectStore.projects" :key="p.projectId" :label="p.name" :value="p.projectId" />
          </FilterSelect>
          <FilterSelect
            class="mac-task-select"
            :empty-values="[null, undefined]"
            label="快捷筛选"
            size="small"
            :model-value="ganttStore.taskFilter"
            @update:model-value="quickFilter"
          >
            <el-option label="全部任务" value="" />
            <el-option label="我的任务" value="mine" />
            <el-option label="今日到期" value="today" />
            <el-option label="已阻塞" value="blocked" />
            <el-option label="我负责的" value="owner" />
          </FilterSelect>
          <el-dropdown v-if="isAdmin" trigger="click">
            <el-button class="btn"><HubIcon name="shield" />系统管理</el-button>
            <template #dropdown
              ><el-dropdown-menu>
                <el-dropdown-item v-for="p in pages.slice(6)" :key="p.path" @click="router.push(p.path)">{{
                  p.label
                }}</el-dropdown-item>
                <el-dropdown-item divided @click="openCreateProject">新建项目</el-dropdown-item>
                <el-dropdown-item
                  v-if="projectStore.currentProject"
                  @click="openEditProject(projectStore.currentProject)"
                  >编辑当前项目</el-dropdown-item
                >
              </el-dropdown-menu></template
            >
          </el-dropdown>
        </div>
      </div>
      <div class="toolbar mac-route-tools"><div id="tools" /></div>
      <div v-if="!ready" class="empty-state" role="status">
        <template v-if="failed"> 工作区加载失败<el-button class="btn" @click="initialize">重试</el-button> </template>
        <span v-else>正在加载工作区…</span>
      </div>
      <template v-else>
        <div v-if="taskStore.error && !route.path.startsWith('/admin')" class="alert" role="alert">
          {{ taskStore.error }} <el-button @click="onTaskUpdated" link type="primary">重试</el-button>
        </div>
        <router-view />
      </template>
    </main>
    <CommandPalette
      ref="palette"
      :readonly="viewer"
      :can-decompose="canDecompose"
      :can-ask-project="canAskProject"
      @refresh="refresh"
      @open-ai="openAi"
    />
    <AiWorkspaceDialog
      v-if="aiFeature"
      v-model:visible="showAi"
      :feature="aiFeature"
      :project-id="projectStore.currentProjectId"
      :project-name="projectStore.currentProject?.name || '当前项目'"
      :initial-prompt="aiPrompt"
      @applied="onTaskUpdated"
    />
    <TaskDetailDrawer
      ref="inspector"
      v-model:visible="showDrawer"
      :source="pages.find((p) => p.path === route.path)?.label"
      :manual="manual"
      :task-id="selectedTaskId"
      :notice-project-id="noticeProjectId"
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
        <FilterSelect id="field-所属项目" v-model="taskForm.projectId" label="所属项目" filterable>
          <el-option v-for="p in editableProjects" :key="p.projectId" :label="p.name" :value="p.projectId" />
        </FilterSelect>
      </div>
      <div class="modal-field">
        <label class="form-label" for="field-任务名称">任务名称</label>
        <el-input
          id="field-任务名称"
          ref="taskTitle"
          v-model="taskForm.title"
          placeholder="请输入任务名称"
        />
      </div>
      <div class="form-row">
        <div class="modal-field">
          <label class="form-label" for="field-负责人">负责人</label>
          <FilterSelect id="field-负责人" :empty-values="[null, undefined]" v-model="taskForm.assigneeId" label="负责人" filterable>
            <el-option label="未分配" value="" />
            <el-option v-for="m in memberStore.members" :key="m.memberId" :label="m.nickname" :value="m.memberId" />
          </FilterSelect>
        </div>
        <div class="modal-field">
          <label class="form-label" for="field-优先级">优先级</label>
          <FilterSelect id="field-优先级" v-model="taskForm.priority" label="优先级">
            <el-option label="低" value="LOW" />
            <el-option label="中" value="MEDIUM" />
            <el-option label="高" value="HIGH" />
            <el-option label="紧急" value="URGENT" />
          </FilterSelect>
        </div>
      </div>
      <div class="form-row-3">
        <div class="modal-field">
          <label class="form-label" for="field-开始日期">开始日期</label>
          <el-date-picker
            id="field-开始日期"
            v-model="taskForm.startDate"
            type="date"
            value-format="YYYY-MM-DD"
            value-on-clear=""
            class="app-form-control"
            @change="setEnd"
          />
        </div>
        <div class="modal-field">
          <label class="form-label" for="field-工期（天）">工期（天）</label>
          <el-input-number
            id="field-工期（天）"
            v-model="taskForm.days"
            class="app-form-control"
            :min="1"
            :precision="0"
            controls-position="right"
            @change="setEnd"
          />
        </div>
        <div class="modal-field">
          <label class="form-label" for="field-截止日期">截止日期</label>
          <el-date-picker
            id="field-截止日期"
            v-model="taskForm.endDate"
            type="date"
            value-format="YYYY-MM-DD"
            value-on-clear=""
            class="app-form-control"
          />
        </div>
      </div>
      <div class="modal-field">
        <label class="form-label" for="field-描述">描述</label>
        <el-input
          id="field-描述"
          v-model="taskForm.description"
          type="textarea"
          :rows="3"
          placeholder="补充任务详情..."
        />
      </div>
      <div class="modal-actions">
        <el-button :disabled="busy" class="btn btn-ghost" @click="showCreateTask = false">取消</el-button>
        <el-button :disabled="busy" class="btn btn-primary" @click="handleCreateTask" type="primary">创建任务</el-button>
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
        <el-input
          id="field-项目名称"
          ref="projectTitle"
          v-model="projectForm.name"
          placeholder="请输入项目名称"
        />
      </div>
      <div class="modal-field">
        <label class="form-label" for="project-desc">描述</label>
        <el-input
          id="project-desc"
          v-model="projectForm.description"
          type="textarea"
          :rows="3"
          placeholder="项目描述..."
        />
      </div>
      <div class="modal-actions">
        <el-button
          v-if="editingProject && isAdmin"
          :disabled="busy"
          class="btn btn-danger"
          style="margin-right: auto"
          @click="handleDeleteProject"
        >
          删除项目
        </el-button>
        <el-button :disabled="busy" class="btn btn-ghost" @click="closeProjectModal">取消</el-button>
        <el-button
          :disabled="busy"
          class="btn btn-primary"
          @click="editingProject ? handleUpdateProject() : handleCreateProject()"
         type="primary">
          {{ editingProject ? '保存修改' : '立即创建' }}
        </el-button>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { confirmRemoval } from '@/composables/confirmRemoval'
import { ref, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import type { InputInstance } from 'element-plus'
import FilterSelect from '@/components/FilterSelect.vue'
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
import NotificationBell from '@/components/NotificationBell.vue'
import { pages } from './navigation'
import { selected, resetSelection, moveFocus } from '@/composables/useTaskSelection'
import dayjs from 'dayjs'
import CommandPalette from '@/components/CommandPalette.vue'
import AiWorkspaceDialog from '@/components/AiWorkspaceDialog.vue'
import { useAiCapabilities } from '@/composables/useAiCapabilities'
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
const noticeProjectId = ref<string>()

const taskTitle = ref<InputInstance>()
const projectTitle = ref<InputInstance>()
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
    noticeProjectId.value = e.detail.noticeProjectId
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
  days: 5 as number | undefined,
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
  if (!inspector.value?.canLeave()) return
  showDrawer.value = false
  projectStore.selectProject(id)
  if (route.path.startsWith('/admin')) router.push('/gantt')
}

async function quickFilter(filter: string) {
  if (!['gantt', 'swimlane'].includes(String(route.name))) await router.push('/gantt')
  if (['gantt', 'swimlane'].includes(String(route.name))) ganttStore.setTaskFilter(filter)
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
const workspaceAi = useAiCapabilities()
const canDecompose = computed(() => {
  const id = projectStore.currentProjectId
  return workspaceAi.value.decompose && !!id && (authStore.isAdmin || ['owner', 'member'].includes(authStore.projectRoles[id] || ''))
})
const canAskProject = computed(() => {
  const id = projectStore.currentProjectId
  return workspaceAi.value.copilot && !!id &&
    (authStore.isAdmin || ['owner', 'member', 'viewer'].includes(authStore.projectRoles[id] || ''))
})
const showAi = ref(false)
const aiFeature = ref<'decompose' | 'copilot'>()
const aiPrompt = ref('')
function openAi(feature: 'decompose' | 'copilot', initialPrompt = '') {
  if (feature === 'decompose' ? !canDecompose.value : !canAskProject.value) return
  aiFeature.value = feature
  aiPrompt.value = initialPrompt
  showAi.value = true
}
watch(() => [projectStore.currentProjectId, authStore.memberId, authStore.isLoggedIn], () => {
  showAi.value = false
  aiFeature.value = undefined
  aiPrompt.value = ''
}, { flush: 'sync' })
const busy = ref(false)
const ready = ref(false)
const failed = ref(false)
function setEnd() {
  const { startDate, days } = taskForm.value
  if (startDate && days !== undefined && days > 0)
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
  window.removeEventListener('cmd-new-task', handleGlobalEvents)
  window.removeEventListener('cmd-open-task', handleGlobalEvents)
  window.removeEventListener('projects-updated', handleProjectsUpdated)
})
</script>
