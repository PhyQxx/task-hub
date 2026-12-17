<template>
  <div v-if="visible" class="inspector-shell" :class="{ overlay }" @click.self="close">
    <aside
      id="task-detail"
      ref="panel"
      class="inspector"
      :role="overlay ? 'dialog' : 'complementary'"
      aria-label="任务详情"
      :aria-modal="overlay || undefined"
    >
      <header>
        <button ref="back" class="icon-btn" aria-label="关闭详情" title="关闭详情" @click="close">
          <HubIcon name="close" /><span><HubIcon name="back" />{{ source }}</span>
        </button>
        <strong tabindex="-1">任务详情</strong>
        <button
          v-if="assistant.canTaskUpdate && task && task.projectId === assistant.projectId && !readonly && !restricted"
          type="button"
          class="ai-pill"
          :disabled="saving || dirty || comments?.hasDraft || comments?.sending || assistant.busy || assistant.taskUpdateLocked"
          @click="openAiUpdate"
        >
          用 AI 更新
        </button>
      </header>
      <div v-if="loading" class="drawer-loading" role="status" aria-label="加载任务详情">
        <div class="spinner" />
      </div>

      <div v-else-if="task" class="drawer-body">
        <p v-if="readonly" class="alert">
          当前项目为只读
        </p>
        <el-form :disabled="readonly" @submit.prevent>
          <div class="drawer-section action-header">
            <div class="action-item">
              <span class="action-label">当前状态</span>
              <el-select
                v-model="form.status"
                aria-label="当前状态"
                :disabled="readonly || restricted"
                placeholder="选择状态"
                class="adaptive-select"
                @change="autoSave"
              >
                <template #prefix>
                  <span class="status-dot-mini" :class="'dot-' + form.status?.toLowerCase()" />
                </template>
                <el-option label="待处理" value="TODO" />
                <el-option label="进行中" value="IN_PROGRESS" />
                <el-option label="已完成" value="DONE" />
                <el-option label="已阻塞" value="BLOCKED" />
              </el-select>
            </div>
            <div class="action-item">
              <span class="action-label">优先级</span>
              <el-select
                v-model="form.priority"
                aria-label="优先级"
                placeholder="选择优先级"
                class="adaptive-select"
                @change="autoSave"
              >
                <el-option label="P0 紧急" value="URGENT" />
                <el-option label="P1 高" value="HIGH" />
                <el-option label="P2 中" value="MEDIUM" />
                <el-option label="P3 低" value="LOW" />
              </el-select>
            </div>
          </div>

          <div class="drawer-section title-section">
            <el-input
              v-model="form.title"
              type="textarea"
              autosize
              aria-label="任务标题"
              placeholder="任务标题"
              class="huge-title-input"
              @blur="autoSave"
            />
          </div>

          <div class="drawer-section details-grid">
            <div class="grid-row">
              <div class="grid-label">
                项目
              </div>
              <el-select
                v-if="!readonly && movableProjects.length > 1"
                v-model="form.projectId"
                aria-label="项目"
                @change="autoSave"
              >
                <el-option v-for="p in movableProjects" :key="p.projectId" :label="p.name" :value="p.projectId" />
              </el-select>
              <span v-else>{{
                projects.projects.find((p) => p.projectId === form.projectId)?.name || form.projectId
              }}</span>
            </div>
            <div class="grid-row">
              <div class="grid-label">
                负责人
              </div>
              <div class="grid-content">
                <el-select
                  v-model="form.assigneeId"
                  aria-label="负责人"
                  :disabled="readonly || restricted"
                  placeholder="未分配"
                  clearable
                  class="full-width-select"
                  @change="autoSave"
                >
                  <el-option
                    v-for="m in memberStore.members"
                    :key="m.memberId"
                    :label="m.nickname"
                    :value="m.memberId"
                  />
                </el-select>
              </div>
            </div>

            <div class="grid-row">
              <div class="grid-label">
                开始日期
              </div>
              <div class="grid-content">
                <el-date-picker
                  v-model="form.startDate"
                  :clearable="false"
                  aria-label="开始日期"
                  type="date"
                  value-format="YYYY-MM-DD"
                  placeholder="设置开始日期"
                  class="full-width-select"
                  @change="autoSave"
                />
              </div>
            </div>

            <div class="grid-row">
              <div class="grid-label">
                截止日期
              </div>
              <div class="grid-content">
                <el-date-picker
                  v-model="form.endDate"
                  :clearable="false"
                  aria-label="截止日期"
                  type="date"
                  value-format="YYYY-MM-DD"
                  placeholder="设置截止日期"
                  class="full-width-select"
                  @change="autoSave"
                />
              </div>
            </div>

            <div class="grid-row">
              <div class="grid-label">
                完成进度
              </div>
              <div class="grid-content slider-content">
                <el-slider v-model="form.progress" aria-label="完成进度" :min="0" :max="100" @change="autoSave" />
                <span class="progress-val">{{ form.progress }}%</span>
              </div>
            </div>
          </div>

          <div class="drawer-section desc-section">
            <div class="section-header">
              任务描述
            </div>
            <el-input
              v-model="form.description"
              aria-label="任务描述"
              type="textarea"
              :rows="3"
              placeholder="添加任务详情、背景或验收标准..."
              class="modern-textarea"
              @blur="autoSave"
            />
          </div>
        </el-form>

        <div class="drawer-section comment-section">
          <div class="section-header">
            讨论
          </div>
          <TaskComments
            ref="comments"
            :key="taskId || 0"
            :readonly="readonly"
            :task-id="String(task.taskId || task.id)"
          />
        </div>
      </div>

      <div v-else class="empty-state" role="alert">
        {{ denied ? '无权查看此任务' : '无法加载任务' }}<el-button v-if="!denied" class="btn" @click="loadTask">
          重试
        </el-button>
      </div>
      <footer v-if="task && !readonly && !loading" class="drawer-footer">
        <el-button
          v-if="isAdmin"
          :disabled="saving"
          class="icon-btn text-danger"
          title="删除任务"
          aria-label="删除任务"
          @click="handleDelete"
        >
          <HubIcon name="trash" />
        </el-button>
        <span role="status" :class="{ 'text-danger': saveError }">{{
          saving ? '保存中…' : saveError ? '保存失败，已保留修改' : dirty ? '未保存' : manual ? '' : '已同步'
        }}</span>
        <el-button v-if="manual" class="btn" :disabled="saving" @click="close">
          取消
        </el-button>
        <el-button v-if="manual || saveError" class="btn btn-primary" :disabled="saving || !dirty" @click="save" type="primary">
          {{ saveError ? '重试' : '保存' }}
        </el-button>
      </footer>
    </aside>
  </div>
</template>

<script setup lang="ts">
import { confirmRemoval } from '@/composables/confirmRemoval'
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useAuthStore, useProjectStore, useTaskStore, useMemberStore } from '@/stores'
import { permissionApi, taskApi } from '@/api'
import { isHandledApiError } from '@/api/sessionGuard'
import { canDeleteTask, canEditProjectRole, getEditableProjects } from '@/utils/permissions'
import { ElMessage } from 'element-plus'
import { following } from '@/composables/useTaskSelection'
import TaskComments from './TaskComments.vue'
import { useAiAssistantStore } from '@/stores/aiAssistant'
const props = defineProps<{ visible: boolean; taskId: string | null; manual?: boolean; source?: string; noticeProjectId?: string }>()
const emit = defineEmits(['update:visible', 'updated', 'deleted'])
const auth = useAuthStore(),
  projects = useProjectStore(),
  tasks = useTaskStore(),
  memberStore = useMemberStore()
const assistant = useAiAssistantStore()
const isAdmin = computed(() => canDeleteTask(auth.role))
const restricted = computed(() => props.manual && !isAdmin.value)
const movableProjects = computed(() =>
  getEditableProjects(
    projects.projects,
    auth.role,
    auth.projectRoles,
    projects.currentProjectId,
    auth.projectRole,
  ),
)
const denied = ref(false)
const readonly = ref(false)
const comments = ref<InstanceType<typeof TaskComments>>()
const panel = ref<HTMLElement>(),
  back = ref<HTMLButtonElement>()
const task = ref<any>(null)
const loading = ref(false),
  saving = ref(false),
  saveError = ref(false)
const form = reactive({
  title: '',
  projectId: '',
  status: 'TODO',
  priority: 'MEDIUM',
  assigneeId: '',
  startDate: '',
  endDate: '',
  progress: 0,
  description: '',
})
const saved = ref('')
const dirty = computed(() => !!task.value && saved.value !== JSON.stringify(form))
const breakpoint = window.matchMedia('(max-width:1199px)')
const overlay = ref(breakpoint.matches)
let generation = 0
let origin: HTMLElement | null = null
let historyEntry = false
let previousIds: string[] = []
let boardOffset: number | undefined
function rows() {
  return Array.from(document.querySelectorAll<HTMLElement>('.main [data-task]'))
}
function restoreFocus(id: string | null) {
  const current = rows()
  const index = previousIds.indexOf(id || '')
  const row = current.find((el) => el.dataset.task === id)
  const target =
    row ||
    (index >= 0 ? current[Math.min(index, current.length - 1)] : undefined) ||
    (origin?.isConnected ? origin : document.querySelector<HTMLElement>('.main .empty-state button,.toolbar button'))
  target?.focus({ preventScroll: true })
}

async function loadTask() {
  const id = props.taskId
  const request = ++generation
  denied.value = false
  loading.value = true
  task.value = null
  saveError.value = false
  try {
    const noticeProject = props.noticeProjectId
    const noticeRole = noticeProject
      ? auth.role === 'admin'
        ? 'owner'
        : (await permissionApi.getMyRole(noticeProject)).data
      : undefined
    if (request !== generation) return
    if (noticeProject && !['owner', 'member', 'viewer'].includes(noticeRole || '')) {
      denied.value = true
      return
    }
    const cached = noticeProject ? undefined : tasks.tasks.find((t) => String(t.taskId || t.id) === id)
    const t = cached || (await taskApi.get(id!)).data
    if (!t || request !== generation) return
    if (noticeProject && String(t.projectId) !== noticeProject) {
      denied.value = true
      return
    }
    const role =
      noticeRole ??
      (auth.role === 'admin'
        ? 'owner'
        : auth.projectRoles[t.projectId]
          ? auth.projectRoles[t.projectId]
          : t.projectId === projects.currentProjectId && auth.projectRole
            ? auth.projectRole
            : (await permissionApi.getMyRole(t.projectId)).data)
    if (request !== generation) return
    readonly.value = !canEditProjectRole(auth.role, role)
    populate(t)
  } catch (e: any) {
    if (request === generation) {
      denied.value = e?.status === 403
      task.value = null
    }
  } finally {
    if (request === generation) loading.value = false
  }
}
function populate(t: any) {
  Object.assign(form, {
    title: t.title,
    projectId: t.projectId,
    status: t.status,
    priority: t.priority || 'MEDIUM',
    assigneeId: t.assigneeId || '',
    startDate: t.startDate || '',
    endDate: t.endDate || '',
    progress: t.progress || 0,
    description: t.description || '',
  })
  saved.value = JSON.stringify(form)
  task.value = t
}
// 拖动或批量修改后，详情跟随列表刷新。正在编辑时保留草稿。
watch(
  () => tasks.tasks,
  (rows) => {
    if (!props.visible || !task.value || dirty.value || saving.value || loading.value) return
    const updated = rows.find((t) => String(t.taskId || t.id) === props.taskId)
    if (updated && updated.projectId === task.value.projectId) populate(updated)
  },
)
function autoSave() {
  if (!props.manual) save()
}
async function save() {
  if (!dirty.value || readonly.value || saving.value || !props.taskId) return
  if (form.startDate && form.endDate && form.startDate > form.endDate) {
    saveError.value = true
    ElMessage.warning('截止日期不能早于开始日期')
    return
  }
  if (!form.title.trim()) {
    saveError.value = true
    ElMessage.warning('请输入任务名称')
    return
  }
  const snapshot = JSON.stringify(form)
  saving.value = true
  saveError.value = false
  try {
    const { projectId, ...fields } = form
    const targetProjectId = projectId && projectId !== task.value?.projectId ? projectId : undefined
    await taskApi.update(props.taskId, {
      ...fields,
      projectId: targetProjectId,
      assigneeId: form.assigneeId || undefined,
      startDate: form.startDate || undefined,
      endDate: form.endDate || undefined,
    })
    if (targetProjectId && task.value) {
      task.value.projectId = targetProjectId
    }
    saved.value = snapshot
    emit('updated')
    if (props.manual && !dirty.value) {
      ElMessage.success('任务已保存')
      if (!comments.value?.hasDraft) emit('update:visible', false)
    }
  } catch (e: any) {
    saveError.value = true
    if (!isHandledApiError(e) && e?.message) {
      ElMessage.error(e.message)
    }
  } finally {
    saving.value = false
  }
  if (!saveError.value && dirty.value) autoSave()
}
async function handleDelete() {
  if (!isAdmin.value || saving.value || !props.taskId) return
  try {
    if (!(await confirmRemoval('确定删除「' + task.value.title + '」？此操作不可撤销。', '删除任务'))) return
    saving.value = true
    await taskApi.delete(props.taskId)
    ElMessage.success('任务已删除')
    emit('deleted')
    emit('update:visible', false)
  } catch (e) {
    if (!isHandledApiError(e) && e instanceof Error) ElMessage.error(e.message || '删除失败')
  } finally {
    saving.value = false
  }
}
function canLeave() {
  if (!props.visible) return true
  if (saving.value || comments.value?.sending) {
    ElMessage.info('保存中，请稍候')
    return false
  }
  return (!dirty.value && !comments.value?.hasDraft) || confirm('还有未保存的内容，确定放弃修改吗？')
}
function openAiUpdate() {
  if (
    !task.value ||
    !props.taskId ||
    readonly.value ||
    restricted.value ||
    saving.value ||
    dirty.value ||
    comments.value?.hasDraft ||
    comments.value?.sending ||
    task.value.projectId !== assistant.projectId
  )
    return
  if (assistant.openTaskUpdate({ taskId: props.taskId, title: task.value.title })) emit('update:visible', false)
}
function close() {
  if (canLeave()) emit('update:visible', false)
}
function resize() {
  overlay.value = breakpoint.matches
}
function syncBackground() {
  for (const row of rows()) {
    const expanded = props.visible && row.dataset.task === props.taskId
    row.setAttribute('aria-expanded', String(expanded))
    if (expanded) row.setAttribute('aria-controls', 'task-detail')
    else row.removeAttribute('aria-controls')
  }
  document
    .querySelectorAll<HTMLElement>('.app-layout > .main, .app-layout > .navigation')
    .forEach((el) => (el.inert = props.visible && overlay.value))
  if (props.visible && overlay.value) back.value?.focus()
}
function onBack() {
  if (!props.visible || !historyEntry) return
  historyEntry = false
  if (canLeave()) emit('update:visible', false)
  else addHistory()
}
function addHistory() {
  history.pushState({ ...history.state, inspecting: true }, '')
  historyEntry = true
}
function keyboard(e: KeyboardEvent) {
  if (
    !props.visible ||
    !['Escape', 'Tab'].includes(e.key) ||
    e.isComposing ||
    e.defaultPrevented ||
    document.querySelector(
      '.el-overlay:not([style*="display: none"]),.el-popper:not([style*="display: none"]),.cmd-overlay,.ctx-menu,.notification-panel',
    )
  )
    return
  if (e.key === 'Escape') {
    e.preventDefault()
    e.stopPropagation()
    close()
  }
  if (e.key === 'Tab' && overlay.value) {
    const nodes = Array.from(panel.value!.querySelectorAll<HTMLElement>('button,input,textarea,[tabindex="0"]')).filter(
      (el) => el.tabIndex >= 0 && el.offsetWidth && !el.matches(':disabled'),
    )
    const first = nodes[0],
      last = nodes.at(-1)
    if (e.shiftKey && document.activeElement === first) {
      e.preventDefault()
      last?.focus()
    } else if (!e.shiftKey && document.activeElement === last) {
      e.preventDefault()
      first?.focus()
    }
  }
}
watch([() => props.visible, () => props.taskId], async ([visible, id]) => {
  if (visible && id) {
    const board = document.querySelector<HTMLElement>('.kanban-board')
    if (board && !overlay.value) boardOffset = board.scrollLeft
    previousIds = rows().map((el) => el.dataset.task!)
    origin = document.activeElement as HTMLElement
    if (overlay.value && !historyEntry) addHistory()
    loadTask()
    await nextTick()
    syncBackground()
    // 并排查看时让右侧被挤出的列可见，收起后回到原来的横向位置。
    if (board && !overlay.value) {
      const card = rows().find((el) => el.dataset.task === id)
      const edge = card && card.getBoundingClientRect().right - board.getBoundingClientRect().right
      if (edge && edge > 0) board.scrollLeft += edge
    }
    if (!overlay.value && origin?.matches(':focus-visible') && !following.value)
      panel.value?.querySelector('strong')?.focus()
    else if (!overlay.value) {
      // WebKit 鼠标点击不给按钮焦点：并排打开时显式聚焦任务行，保证 ↑↓ 继续联动。
      const row = rows().find((el) => el.dataset.task === id)
      if (document.activeElement !== row) row?.focus({ preventScroll: true })
    }
  } else {
    generation++
    task.value = null
    if (historyEntry && history.state?.inspecting) history.back()
    historyEntry = false
    await nextTick()
    syncBackground()
    const board = document.querySelector<HTMLElement>('.kanban-board')
    if (board && boardOffset !== undefined) board.scrollLeft = boardOffset
    boardOffset = undefined
    restoreFocus(id)
  }
})
watch(overlay, async (v) => {
  if (v && props.visible && !historyEntry) addHistory()
  await nextTick()
  syncBackground()
})
onMounted(() => {
  breakpoint.addEventListener('change', resize)
  window.addEventListener('keydown', keyboard, true)
  window.addEventListener('popstate', onBack)
})
onBeforeUnmount(() => {
  breakpoint.removeEventListener('change', resize)
  window.removeEventListener('keydown', keyboard, true)
  window.removeEventListener('popstate', onBack)
})
defineExpose({ canLeave })
</script>
