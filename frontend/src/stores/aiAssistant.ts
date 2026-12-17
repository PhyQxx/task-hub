import { computed, nextTick, ref, watch } from 'vue'
import { defineStore } from 'pinia'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import dayjs from 'dayjs'
import { aiApi, type ProjectRiskItem, type WorkLogDraft } from '@/api/ai'
import {
  aiWorkspaceApi,
  type TaskDraft,
  type TaskEstimate,
  type TaskSource,
} from '@/api/aiWorkspace'
import { useAiCapabilities } from '@/composables/useAiCapabilities'
import {
  aiAssistantError,
  askCopilot,
  detectIntent,
  isCopilotAnswer,
  type AiIntent,
} from '@/composables/useAiAssistantChat'
import { commitTaskDraft, msUntilExpiry } from '@/composables/useTaskDraft'
import { openDetail } from '@/composables/useTaskSelection'
import { requestWorklogPrefill } from '@/composables/useWorklogPrefill'
import { useAuthStore, useGanttStore, useProjectStore, useTaskStore } from '@/stores'

export type AiCapability = AiIntent
export type AiMode = 'auto' | 'qa' | 'draft'

export interface AiCardDraft {
  type: 'draft'
  id: string
  prompt: string
  status: 'pending' | 'uncertain' | 'committed' | 'expired'
  draft: TaskDraft
  reason?: string
  error?: string
  taskIds?: string[]
  committing?: boolean
}
export interface AiCardRisk {
  type: 'risk'
  items: ProjectRiskItem[]
}
export interface AiCardWorklog {
  type: 'worklog'
  draft: WorkLogDraft
  logDate: string
}
export interface AiCardEstimate {
  type: 'estimate'
  taskId?: string
  title?: string
  result?: TaskEstimate
  error?: string
  loading?: boolean
}
export interface AiCardJump {
  type: 'jump'
  target: 'schedule'
}
export type AiCard = AiCardDraft | AiCardRisk | AiCardWorklog | AiCardEstimate | AiCardJump

export interface AiMessage {
  id: string
  role: 'user' | 'assistant' | 'system'
  text: string
  pending?: boolean
  error?: boolean
  card?: AiCard
  sources?: TaskSource[]
  meta?: string
}

export interface AiChat {
  messages: AiMessage[]
  sessionId?: string
  text: string
  mode: AiMode
}

export interface AiSuggestion {
  key: string
  label: string
  sub: string
  capability: AiCapability
  action: 'ask' | 'run' | 'fill' | 'jump'
  arg: string
}

export interface AiCapabilityInfo {
  key: AiCapability
  name: string
  short: string
  icon: string
  desc: string
  example: string
  write: boolean
}

export const AI_CAPABILITIES: AiCapabilityInfo[] = [
  {
    key: 'qa',
    name: '项目问答',
    short: '问答',
    icon: 'chat',
    desc: '基于当前项目的任务状态，回答概况、已完成、阻塞和逾期。',
    example: '当前项目有哪些逾期的任务？',
    write: false,
  },
  {
    key: 'risk',
    name: '项目风险',
    short: '查风险',
    icon: 'info',
    desc: '检查逾期、前置延误影响和近两周容量，只读不改任务。',
    example: '当前项目有哪些风险？',
    write: false,
  },
  {
    key: 'estimate',
    name: '历史工时参考',
    short: '查工时参考',
    icon: 'clock',
    desc: '同项目同标签的已完成任务满 3 项时，给出中位数和区间。',
    example: '同类任务一般要多久？',
    write: false,
  },
  {
    key: 'draft',
    name: '自然语言建单',
    short: '建单',
    icon: 'magic',
    desc: '把一段需求拆成任务预览，明确确认后才批量创建。',
    example: '1. 快捷填报支持从历史记录复制字段\n2. 多维表格列宽可拖动，并记住设置\n3. 移动端快捷填报入口放到首页',
    write: true,
  },
  {
    key: 'worklog',
    name: '日志草稿',
    short: '起草日志',
    icon: 'worklog',
    desc: '用你当天在项目里的记录起草日志，填入表单后仍要手动提交。',
    example: '生成今天的工作日志草稿',
    write: false,
  },
  {
    key: 'schedule',
    name: '智能排程',
    short: '排程',
    icon: 'people',
    desc: '为未分配任务推荐负责人，确认后只改负责人、不改日期。',
    example: '为未分配的任务推荐负责人',
    write: true,
  },
]

const SAMPLE_PROMPT = AI_CAPABILITIES.find((c) => c.key === 'draft')?.example || ''
const SUGGESTIONS: Record<string, AiSuggestion> = {
  risk: {
    key: 'risk',
    label: '当前项目有哪些风险？',
    sub: '逾期、影响链与容量',
    capability: 'risk',
    action: 'run',
    arg: '当前项目有哪些风险？',
  },
  qa: {
    key: 'qa',
    label: '当前项目进展如何？',
    sub: '项目问答',
    capability: 'qa',
    action: 'ask',
    arg: '当前项目进展如何？',
  },
  draft: {
    key: 'draft',
    label: '把一段需求拆成任务',
    sub: '先出预览，确认后创建',
    capability: 'draft',
    action: 'fill',
    arg: SAMPLE_PROMPT,
  },
  worklog: {
    key: 'worklog',
    label: '生成今天的工作日志草稿',
    sub: '填入表单后手动提交',
    capability: 'worklog',
    action: 'run',
    arg: '生成今天的工作日志草稿',
  },
  estimate: {
    key: 'estimate',
    label: '参考同类任务花了多久',
    sub: '历史工时参考',
    capability: 'estimate',
    action: 'run',
    arg: '看看同类任务花了多久',
  },
  schedule: {
    key: 'schedule',
    label: '为未分配任务推荐负责人',
    sub: '在甘特图中排程',
    capability: 'schedule',
    action: 'jump',
    arg: '',
  },
  done: {
    key: 'done',
    label: '有哪些任务已完成？',
    sub: '项目问答',
    capability: 'qa',
    action: 'ask',
    arg: '当前项目有哪些任务已完成？',
  },
}
// 建议卡按路由排序：甘特图优先风险，看板优先建单，工作日志优先日志草稿。
const SUGGESTION_ORDER: Record<string, string[]> = {
  gantt: ['risk', 'qa', 'draft', 'worklog', 'schedule', 'estimate', 'done'],
  kanban: ['draft', 'schedule', 'risk', 'qa', 'estimate', 'worklog', 'done'],
  worklog: ['worklog', 'qa', 'risk', 'draft', 'estimate', 'done', 'schedule'],
  default: ['qa', 'risk', 'draft', 'worklog', 'estimate', 'schedule', 'done'],
}
const CANNED: Record<AiCapability, string> = {
  qa: '当前项目进展如何？',
  risk: '当前项目有哪些风险？',
  estimate: '看看同类任务花了多久',
  worklog: '生成今天的工作日志草稿',
  draft: SAMPLE_PROMPT,
  schedule: '为未分配的任务推荐负责人',
}
const STATUS_TEXT: Record<AiCapability, string> = {
  qa: '正在读取项目数据',
  risk: '正在检查项目风险',
  estimate: '正在准备工时参考',
  worklog: '正在起草日志',
  draft: '正在生成任务预览',
  schedule: '正在打开智能排程',
}

type Runner = (
  id: string,
  text: string,
  message: AiMessage,
  user: AiMessage,
  signal: AbortSignal,
) => Promise<void>

const EMPTY_CHAT: AiChat = { messages: [], text: '', mode: 'auto' }

function isPendingDraft(card?: AiCard): card is AiCardDraft {
  return card?.type === 'draft' && (card.status === 'pending' || card.status === 'uncertain')
}

function uniqueSources(sources: TaskSource[] | undefined): TaskSource[] {
  return [...new Map((sources || []).filter((s) => s?.taskId).map((s) => [s.taskId, s])).values()]
}

/**
 * AI 助手的全局状态：悬浮钮开关、按项目隔离的对话、待确认卡片数。
 * 对话只存在内存里；权限仍由各接口在服务端校验，这里的 can() 只决定入口和建议卡的显示。
 */
export const useAiAssistantStore = defineStore('aiAssistant', () => {
  const auth = useAuthStore()
  const projects = useProjectStore()
  const tasks = useTaskStore()
  const gantt = useGanttStore()
  const router = useRouter()
  const capabilities = useAiCapabilities()

  const open = ref(false)
  const catalogOpen = ref(false)
  const busy = ref(false)
  const status = ref('')
  const delayImpactOpen = ref(false)
  const weeklyReportOpen = ref(false)
  const taskUpdateOpen = ref(false)
  const taskUpdateCommitState = ref<'idle' | 'sending' | 'uncertain'>('idle')
  const taskUpdateReviewProjects = ref<string[]>([])
  const taskUpdateTarget = ref<{ taskId: string; title: string }>()

  const chats = ref<Record<string, AiChat>>({})
  const timers = new Map<string, ReturnType<typeof setTimeout>>()
  let active: AbortController | undefined
  let sequence = 0

  const projectId = computed(() => projects.currentProjectId || '')
  const currentChat = computed<AiChat>(() => chats.value[projectId.value] || EMPTY_CHAT)
  const hasConversation = computed(() => currentChat.value.messages.length > 0)
  const pendingCount = computed(
    () =>
      Object.values(chats.value)
        .flatMap((chat) => chat.messages)
        .filter((message) => isPendingDraft(message.card)).length,
  )
  const delayImpactEnabled = computed(() => capabilities.value.delayImpact === true)
  const canDelayImpact = computed(
    () => auth.isLoggedIn && !!projectId.value && delayImpactEnabled.value &&
      ['admin', 'owner', 'member', 'viewer'].includes(roleOf(projectId.value)),
  )
  const canDelayCompare = computed(() => canDelayImpact.value && capabilities.value.delayCompare === true)
  const canDelayMitigation = computed(
    () => canDelayImpact.value && capabilities.value.delayMitigation === true &&
      ['admin', 'owner', 'member'].includes(roleOf(projectId.value)),
  )
  const delayImpactScope = computed(() => JSON.stringify([auth.memberId, projectId.value]))
  const weeklyReportEnabled = computed(() => capabilities.value.weeklyReport === true)
  const canWeeklyReport = computed(
    () => auth.isLoggedIn && !!projectId.value && weeklyReportEnabled.value &&
      ['admin', 'owner', 'member', 'viewer'].includes(roleOf(projectId.value)),
  )
  const weeklyReportScope = computed(() => JSON.stringify([auth.memberId, projectId.value]))
  const taskUpdateEnabled = computed(() => capabilities.value.taskUpdate === true)
  const taskUpdateLocked = computed(() => taskUpdateCommitState.value !== 'idle')
  const taskUpdateNeedsReview = computed(() => taskUpdateReviewProjects.value.includes(projectId.value))
  const canTaskUpdate = computed(
    () =>
      auth.isLoggedIn &&
      !!projectId.value &&
      taskUpdateEnabled.value &&
      ['admin', 'owner', 'member'].includes(roleOf(projectId.value)),
  )
  const taskUpdateScope = computed(() =>
    JSON.stringify([auth.memberId, projectId.value, taskUpdateTarget.value?.taskId]),
  )
  const available = computed(
    () =>
      auth.isLoggedIn &&
      (canTaskUpdate.value || canWeeklyReport.value || canDelayImpact.value ||
        Object.entries(capabilities.value).some(([key, value]) => key !== 'taskUpdate' && key !== 'weeklyReport' && key !== 'delayImpact' && key !== 'delayCompare' && key !== 'delayMitigation' && value)),
  )
  const projectItems = computed(() => [
    { id: '', label: '全部项目' },
    ...projects.projects.map((p) => ({ id: p.projectId, label: p.name })),
  ])
  const welcomeText = computed(() => {
    if (!projectId.value) return '选择项目后，可以问答、建单、查风险、起草日志。'
    const usable = AI_CAPABILITIES.filter((c) => can(c.key))
    const actions = [...usable.map((c) => c.short), ...(canWeeklyReport.value ? ['起草项目周报'] : []), ...(canDelayImpact.value ? ['推演延期影响'] : [])]
    if (!actions.length) return '当前项目没有可用的 AI 能力。'
    const writes = usable.some((c) => c.write)
    return `可以${actions.join('、')}。${
      writes ? '写入操作会先给你预览。' : '所有结果都只读，不会改动项目。'
    }`
  })

  function ensureChat(id: string): AiChat {
    if (!chats.value[id]) chats.value[id] = { messages: [], text: '', mode: 'auto' }
    return chats.value[id]
  }

  watch(
    projectId,
    (id, before) => {
      stop()
      rememberTaskUpdateVerification(before)
      closeTaskUpdate(true)
      closeWeeklyReport()
      closeDelayImpact()
      ensureChat(id)
    },
    { flush: 'sync', immediate: true },
  )
  // 换账号或退出登录时清空全部对话。
  watch(
    () => [auth.memberId, auth.isLoggedIn] as const,
    () => {
      stop()
      closeTaskUpdate(true)
      closeWeeklyReport()
      closeDelayImpact()
      taskUpdateReviewProjects.value = []
      open.value = false
      catalogOpen.value = false
      for (const timer of timers.values()) clearTimeout(timer)
      timers.clear()
      chats.value = {}
    },
    { flush: 'sync' },
  )

  /* ---------- 权限（与各接口的服务端规则一致） ---------- */
  function roleOf(id: string): string {
    if (auth.isAdmin) return 'admin'
    return auth.projectRoles[id] || (id === projects.currentProjectId ? auth.projectRole : '') || ''
  }
  function enabled(capability: AiCapability): boolean {
    switch (capability) {
      case 'qa':
      case 'estimate':
        return capabilities.value.copilot
      case 'risk':
        return capabilities.value.projectRisk
      case 'draft':
        return capabilities.value.decompose
      case 'worklog':
        return capabilities.value.workLogDraft
      case 'schedule':
        return capabilities.value.schedule
    }
  }
  function can(capability: AiCapability, id: string = projectId.value): boolean {
    if (!id || !enabled(capability)) return false
    const role = roleOf(id)
    const editable = role === 'admin' || role === 'owner' || role === 'member'
    switch (capability) {
      case 'draft':
      case 'worklog':
        return editable
      case 'schedule':
        return role === 'admin'
      default:
        return editable || role === 'viewer'
    }
  }
  function suggestions(routeName?: string): AiSuggestion[] {
    const order = SUGGESTION_ORDER[routeName || ''] || SUGGESTION_ORDER.default
    return order.map((key) => SUGGESTIONS[key]).filter((s) => can(s.capability)).slice(0, 4)
  }
  function catalog() {
    return AI_CAPABILITIES.map((info) => {
      const on = enabled(info.key)
      const usable = can(info.key)
      let state = '未开启'
      if (on && !projectId.value) state = '选择项目后可用'
      else if (usable) state = info.write ? '写入需确认' : '可用'
      else if (on && projectId.value) state = info.key === 'schedule' ? '仅管理员' : '需编辑权限'
      const allowedWithoutProject = !projectId.value && (info.key !== 'schedule' || auth.isAdmin)
      return { ...info, on, usable, state, allowed: on && (usable || allowedWithoutProject) }
    })
  }

  /* ---------- 面板开关 ---------- */
  function openPanel(options: { text?: string; mode?: AiMode } = {}) {
    const chat = ensureChat(projectId.value)
    if (options.mode) chat.mode = options.mode
    if (options.text) chat.text = options.text
    open.value = true
  }
  watch(
    canTaskUpdate,
    (allowed) => {
      if (allowed) return
      rememberTaskUpdateVerification(projectId.value)
      closeTaskUpdate(true)
    },
    { flush: 'sync' },
  )

  watch(canWeeklyReport, (allowed) => {
    if (!allowed) closeWeeklyReport()
  }, { flush: 'sync' })

  function openWeeklyReport(): boolean {
    if (!canWeeklyReport.value || busy.value || !closeTaskUpdate()) return false
    closeDelayImpact()
    weeklyReportOpen.value = true
    catalogOpen.value = false
    open.value = true
    return true
  }
  function closeWeeklyReport() {
    weeklyReportOpen.value = false
  }

  watch(canDelayImpact, (allowed) => {
    if (!allowed) closeDelayImpact()
  }, { flush: 'sync' })

  function openDelayImpact(): boolean {
    if (!canDelayImpact.value || busy.value || !closeTaskUpdate()) return false
    closeWeeklyReport()
    delayImpactOpen.value = true
    catalogOpen.value = false
    open.value = true
    return true
  }
  function closeDelayImpact() {
    delayImpactOpen.value = false
  }

  function rememberTaskUpdateVerification(id?: string) {
    if (id && taskUpdateLocked.value && !taskUpdateReviewProjects.value.includes(id))
      taskUpdateReviewProjects.value.push(id)
  }
  function acknowledgeTaskUpdateVerification() {
    taskUpdateReviewProjects.value = taskUpdateReviewProjects.value.filter((id) => id !== projectId.value)
  }

  function openTaskUpdate(target?: { taskId: string; title: string }): boolean {
    if (!canTaskUpdate.value || busy.value || taskUpdateLocked.value) return false
    closeWeeklyReport()
    closeDelayImpact()
    taskUpdateTarget.value = target
    taskUpdateOpen.value = true
    catalogOpen.value = false
    open.value = true
    return true
  }
  function closeTaskUpdate(force = false) {
    if (!force && taskUpdateLocked.value) return false
    taskUpdateOpen.value = false
    taskUpdateTarget.value = undefined
    taskUpdateCommitState.value = 'idle'
    return true
  }

  function closePanel() {
    if (!closeTaskUpdate()) return
    closeWeeklyReport()
    closeDelayImpact()
    open.value = false
    catalogOpen.value = false
    stop()
  }
  function toggleCatalog(next = !catalogOpen.value) {
    catalogOpen.value = next && open.value
  }
  function setText(value: string) {
    ensureChat(projectId.value).text = value
  }
  function setMode(mode: AiMode) {
    ensureChat(projectId.value).mode = mode
  }

  /* ---------- 会话 ---------- */
  function push(id: string, message: Omit<AiMessage, 'id'>): AiMessage {
    const chat = ensureChat(id)
    chat.messages.push({ id: `m${Date.now().toString(36)}${(++sequence).toString(36)}`, ...message })
    return chat.messages[chat.messages.length - 1]
  }
  function blocked(text: string) {
    const id = projectId.value
    push(id, { role: 'user', text })
    push(id, { role: 'assistant', text: '你没有权限在这个项目使用此功能。', error: true, meta: '已拦截' })
  }
  function stop() {
    if (!active) return
    active.abort()
    active = undefined
    busy.value = false
    status.value = ''
  }
  function newConversation() {
    if (busy.value) return
    const id = projectId.value
    const chat = ensureChat(id)
    for (const message of chat.messages) if (message.card?.type === 'draft') disarm(message.card.id)
    const sessionId = chat.sessionId
    chat.messages = []
    chat.sessionId = undefined
    if (sessionId) {
      aiWorkspaceApi
        .deleteSession(id, sessionId, new AbortController().signal)
        .then(({ data }) => {
          if (data !== true) throw new Error('Invalid deletion receipt')
        })
        .catch(() => {
          // 会话已过期或功能已关闭时服务端会拒绝；旧会话 30 分钟后也会自动清理。
        })
    }
    ElMessage.success('已开始新对话')
  }

  /* ---------- 发送与生成 ---------- */
  function send() {
    const id = projectId.value
    const chat = ensureChat(id)
    const text = chat.text.trim()
    if (!text || busy.value) return
    if (!id) {
      ElMessage.warning('请先选择一个项目')
      return
    }
    const target: AiCapability = chat.mode === 'draft' ? 'draft' : chat.mode === 'qa' ? 'qa' : detectIntent(text)
    if (!can(target, id)) return blocked(text)
    chat.text = ''
    exchange(target, text)
  }
  function run(capability: AiCapability, text = CANNED[capability]) {
    if (busy.value) return
    const id = projectId.value
    if (!id || !can(capability, id)) return blocked(text)
    exchange(capability, text)
  }
  function runSuggestion(suggestion: AiSuggestion) {
    if (suggestion.action === 'ask' || suggestion.action === 'run') return run(suggestion.capability, suggestion.arg)
    if (suggestion.action === 'jump') return gotoSchedule()
    const chat = ensureChat(projectId.value)
    chat.text = suggestion.arg
    chat.mode = 'draft'
  }
  function exchange(capability: AiCapability, text: string) {
    const id = projectId.value
    const user = push(id, { role: 'user', text })
    void generate(capability, text, id, user)
  }

  const runQa: Runner = async (id, text, message, user, signal) => {
    const chat = ensureChat(id)
    const { answer, recovered } = await askCopilot({
      projectId: id,
      question: text,
      sessionId: chat.sessionId,
      signal,
      onStatus: () => {
        status.value = '正在读取当前项目的可见任务'
      },
      onText: (line) => {
        message.text += (message.text ? '\n' : '') + line
      },
    })
    if (!isCopilotAnswer(answer)) throw new Error('Invalid answer')
    chat.sessionId = answer.sessionId
    message.text = answer.answer
    message.sources = uniqueSources(answer.sources)
    message.meta = answer.mode === 'model' ? '模型整理' : '规则结果'
    if (recovered) {
      chat.messages.splice(Math.max(0, chat.messages.indexOf(user)), 0, {
        id: `m${Date.now().toString(36)}${(++sequence).toString(36)}`,
        role: 'system',
        text: '之前的会话已过期，已开始新的会话。',
      })
    }
  }
  const runRisk: Runner = async (id, _text, message, _user, signal) => {
    const { data } = await aiApi.projectRisk(id, signal)
    if (data?.projectId !== id || !Array.isArray(data.items)) throw new Error('Invalid report')
    message.text = data.items.length
      ? `发现 ${data.items.length} 项需要关注的情况，事实由规则计算。`
      : '当前没有发现逾期、前置延误或容量风险。'
    message.meta = data.asOf ? `规则结果 · ${data.asOf}` : '规则结果'
    // 风险项的标题是类别名而不是任务名，卡片内每项已有「查看任务」，不再重复出依据芯片
    message.card = { type: 'risk', items: data.items }
  }
  const runDraft: Runner = async (id, text, message, _user, signal) => {
    const { data } = await aiWorkspaceApi.decompose(id, text, signal)
    if (!data?.draftId || !Array.isArray(data.tasks) || !data.tasks.length) throw new Error('Invalid draft')
    message.text = `按你的描述整理出 ${data.tasks.length} 项任务。确认前不会写入。`
    message.meta = data.mode === 'model' ? '模型建议' : '规则拆解'
    message.card = { type: 'draft', id: data.draftId, prompt: text, status: 'pending', draft: data }
    armExpiry(message)
  }
  const runWorklog: Runner = async (id, _text, message, _user, signal) => {
    const logDate = dayjs().format('YYYY-MM-DD')
    const { data } = await aiApi.workLogDraft({ projectId: id, logDate }, signal)
    if (
      !data ||
      !['model', 'rules', 'no_data'].includes(data.mode) ||
      [data.todayDone, data.tomorrowPlan, data.blockedReason].some((part) => typeof part !== 'string') ||
      !Array.isArray(data.sources)
    )
      throw new Error('Invalid draft')
    message.text =
      data.mode === 'no_data'
        ? '没有找到你在这个项目和日期的可用记录，不生成推测内容。'
        : '根据你今天在这个项目里的记录起草，明日计划只是建议。'
    message.meta = data.mode === 'model' ? '模型整理' : data.mode === 'no_data' ? '无记录' : '规则草稿'
    message.card = { type: 'worklog', draft: data, logDate }
    message.sources = uniqueSources(
      data.sources.flatMap((source) => (source.taskId ? [{ taskId: source.taskId, label: source.label }] : [])),
    )
  }
  const runEstimate: Runner = async (_id, _text, message) => {
    message.text = '挑一个任务，我用同项目、同标签的已完成任务做参考。'
    message.meta = '只读'
    message.card = { type: 'estimate' }
  }
  const runSchedule: Runner = async (_id, _text, message) => {
    message.text = '智能排程在甘特图中进行：为未分配的任务推荐负责人，确认后只改负责人。'
    message.card = { type: 'jump', target: 'schedule' }
  }
  const RUNNERS: Record<AiCapability, Runner> = {
    qa: runQa,
    risk: runRisk,
    draft: runDraft,
    worklog: runWorklog,
    estimate: runEstimate,
    schedule: runSchedule,
  }
  // 一次只跑一个请求；中断或切换项目时保留已收到的文字，标为「已停止」。
  async function generate(capability: AiCapability, text: string, id: string, user: AiMessage) {
    if (busy.value) return
    const controller = new AbortController()
    active = controller
    busy.value = true
    status.value = STATUS_TEXT[capability]
    const message = push(id, { role: 'assistant', text: '', pending: true })
    try {
      await RUNNERS[capability](id, text, message, user, controller.signal)
    } catch (e) {
      if (controller.signal.aborted) {
        message.text = message.text || '已停止。'
        message.card = undefined
        message.sources = undefined
      } else {
        message.text = aiAssistantError(e, '这次没有拿到结果，请稍后重试。')
        message.error = true
        message.card = undefined
        message.sources = undefined
        message.meta = undefined
      }
    } finally {
      message.pending = false
      if (active === controller) {
        active = undefined
        busy.value = false
        status.value = ''
      }
    }
  }

  /* ---------- 建单卡片 ---------- */
  function findMessage(cardId: string): AiMessage | undefined {
    for (const chat of Object.values(chats.value)) {
      const found = chat.messages.find((message) => message.card?.type === 'draft' && message.card.id === cardId)
      if (found) return found
    }
    return undefined
  }
  function cardOf<T extends AiCard['type']>(messageId: string, type: T) {
    const message = chats.value[projectId.value]?.messages.find((m) => m.id === messageId)
    const card = message?.card
    return card?.type === type
      ? { message: message as AiMessage, card: card as Extract<AiCard, { type: T }> }
      : undefined
  }
  function disarm(cardId: string) {
    const timer = timers.get(cardId)
    if (timer) clearTimeout(timer)
    timers.delete(cardId)
  }
  function armExpiry(message: AiMessage) {
    const card = message.card
    if (card?.type !== 'draft') return
    disarm(card.id)
    timers.set(
      card.id,
      setTimeout(() => expireDraft(card.id, '预览已超过 15 分钟有效期，请重新生成。'), Math.max(0, msUntilExpiry(card.draft.expiresAt))),
    )
  }
  function expireDraft(cardId: string, reason: string) {
    const card = findMessage(cardId)?.card
    if (!isPendingDraft(card)) return
    card.status = 'expired'
    card.reason = reason
    card.error = undefined
    disarm(cardId)
  }
  async function commitDraft(messageId: string) {
    if (busy.value) return
    const found = cardOf(messageId, 'draft')
    const card = found?.card
    if (!found || !isPendingDraft(card) || card.committing) return
    card.committing = true
    const result = await commitTaskDraft(card.draft.draftId)
    card.committing = false
    if (!result.ok) {
      if (result.kind === 'expired') {
        card.status = 'expired'
        card.reason = result.message
        disarm(card.id)
      } else {
        card.status = result.kind === 'uncertain' ? 'uncertain' : 'pending'
        card.error = result.message
      }
      return
    }
    card.status = 'committed'
    card.taskIds = result.taskIds
    card.error = undefined
    disarm(card.id)
    found.message.text = `已创建 ${result.taskIds.length} 项任务。`
    found.message.meta = '已完成'
    // 项目版本已变，同一项目里其余待确认的预览提交时会被服务端拒绝，这里直接标记失效。
    for (const other of chats.value[projectId.value]?.messages || []) {
      if (other.card?.type === 'draft' && other.card.id !== card.id && isPendingDraft(other.card))
        expireDraft(other.card.id, '项目已变更，这份预览不再有效。请重新生成。')
    }
    refreshTasks(projectId.value)
    ElMessage.success(`已创建 ${result.taskIds.length} 项任务`)
  }
  function dropDraft(messageId: string) {
    if (busy.value) return
    const card = cardOf(messageId, 'draft')?.card
    if (!isPendingDraft(card)) return
    card.status = 'expired'
    card.reason = '你放弃了这份预览。'
    card.error = undefined
    disarm(card.id)
  }
  function regenerateDraft(messageId: string) {
    const card = cardOf(messageId, 'draft')?.card
    if (!card || busy.value || !can('draft')) return
    exchange('draft', card.prompt)
  }

  /* ---------- 工时参考 ---------- */
  async function pickEstimate(messageId: string, taskId: string) {
    if (busy.value) return
    const id = projectId.value
    const found = cardOf(messageId, 'estimate')
    const card = found?.card
    if (!found || !card) return
    const controller = new AbortController()
    active = controller
    busy.value = true
    status.value = STATUS_TEXT.estimate
    card.loading = true
    card.error = undefined
    try {
      const { data } = await aiWorkspaceApi.estimate(id, taskId, controller.signal)
      if (!data || typeof data.samples !== 'number' || !Array.isArray(data.sources))
        throw new Error('Invalid estimate')
      card.taskId = taskId
      card.title = tasks.tasks.find((task) => String(task.taskId || task.id) === taskId)?.title || taskId
      card.result = data
      found.message.text = `「${card.title}」的工时参考如下。`
      found.message.sources = uniqueSources(data.sources)
      found.message.meta = '规则结果'
    } catch (e) {
      if (!controller.signal.aborted) card.error = aiAssistantError(e, '工时参考暂不可用，请稍后重试。')
    } finally {
      card.loading = false
      if (active === controller) {
        active = undefined
        busy.value = false
        status.value = ''
      }
    }
  }

  /* ---------- 跳转与联动 ---------- */
  function refreshTasks(id: string) {
    tasks.fetchTasks(id)
    if (router.currentRoute.value.name === 'gantt') gantt.fetchGanttData(id)
    window.dispatchEvent(new Event('task-updated'))
  }
  function openTask(taskId: string) {
    openDetail(taskId, false, projectId.value)
  }
  async function fillWorklog(messageId: string) {
    const card = cardOf(messageId, 'worklog')?.card
    if (!card || card.draft.mode === 'no_data') return
    requestWorklogPrefill({
      logDate: card.logDate,
      todayProgress: card.draft.todayDone,
      tomorrowPlan: card.draft.tomorrowPlan,
      blockers: card.draft.blockedReason,
    })
    closePanel()
    if (router.currentRoute.value.path !== '/worklog') await router.push('/worklog')
    ElMessage.success('草稿已填入工作日志，提交前请核对')
  }
  async function gotoSchedule() {
    if (!auth.isAdmin) {
      ElMessage.warning('仅管理员可使用智能排程')
      return
    }
    if (!enabled('schedule')) {
      ElMessage.warning('智能排程未开启')
      return
    }
    await router.push('/gantt')
    await nextTick()
    window.dispatchEvent(new CustomEvent('cmd-smart-schedule'))
  }
  function switchProject(id: string) {
    if (id === projectId.value) return
    window.dispatchEvent(new CustomEvent('cmd-select-project', { detail: { id } }))
    if (projects.currentProjectId !== id) return
    ElMessage.success(id ? `已切换到「${projects.currentProject?.name || id}」` : '已切换到全部项目')
  }
  function tryCapability(capability: AiCapability) {
    catalogOpen.value = false
    if (!projectId.value) {
      ElMessage.warning('请先选择一个项目')
      return
    }
    const info = AI_CAPABILITIES.find((c) => c.key === capability)
    // 第一期排程仍在甘特图的原弹窗里完成，这里只负责跳转。
    if (capability === 'schedule') return gotoSchedule()
    if (capability === 'qa' || capability === 'draft' || capability === 'estimate') {
      const chat = ensureChat(projectId.value)
      chat.text = capability === 'estimate' ? CANNED.estimate : info?.example || ''
      chat.mode = capability === 'draft' ? 'draft' : 'auto'
      return
    }
    run(capability)
  }

  return {
    open,
    catalogOpen,
    busy,
    status,
    chats,
    projectId,
    currentChat,
    hasConversation,
    pendingCount,
    available,
    canDelayImpact,
    canDelayCompare,
    canDelayMitigation,
    delayImpactEnabled,
    delayImpactOpen,
    delayImpactScope,
    openDelayImpact,
    closeDelayImpact,
    canWeeklyReport,
    weeklyReportEnabled,
    weeklyReportOpen,
    weeklyReportScope,
    openWeeklyReport,
    closeWeeklyReport,
    canTaskUpdate,
    taskUpdateEnabled,
    taskUpdateLocked,
    taskUpdateNeedsReview,
    taskUpdateCommitState,
    acknowledgeTaskUpdateVerification,
    taskUpdateOpen,
    taskUpdateScope,
    taskUpdateTarget,
    openTaskUpdate,
    closeTaskUpdate,
    refreshTasks,
    projectItems,
    welcomeText,
    can,
    enabled,
    suggestions,
    catalog,
    openPanel,
    closePanel,
    toggleCatalog,
    setText,
    setMode,
    newConversation,
    send,
    run,
    runSuggestion,
    stop,
    commitDraft,
    dropDraft,
    regenerateDraft,
    pickEstimate,
    openTask,
    fillWorklog,
    gotoSchedule,
    switchProject,
    tryCapability,
  }
})
