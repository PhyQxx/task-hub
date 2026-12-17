// @vitest-environment happy-dom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h } from 'vue'
import { createPinia, setActivePinia } from 'pinia'
import { useAiAssistantStore } from '@/stores/aiAssistant'
import { useAuthStore, useProjectStore, useTaskStore } from '@/stores'
import { aiWorkspaceApi } from '@/api/aiWorkspace'
import { aiApi } from '@/api/ai'
import { detectIntent } from '@/composables/useAiAssistantChat'
import { clearWorklogPrefill, useWorklogPrefill } from '@/composables/useWorklogPrefill'
import { commitTaskDraft } from '@/composables/useTaskDraft'

const push = vi.fn().mockResolvedValue(undefined)
vi.mock('vue-router', () => ({
  useRouter: () => ({ push, currentRoute: { value: { path: '/gantt', name: 'gantt' } } }),
  useRoute: () => ({ path: '/gantt', name: 'gantt' }),
}))
vi.mock('@/api/aiWorkspace', () => ({
  aiWorkspaceApi: { askStream: vi.fn(), decompose: vi.fn(), commit: vi.fn(), deleteSession: vi.fn(), estimate: vi.fn() },
}))
vi.mock('@/api/ai', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/ai')>()),
  aiApi: { capabilities: vi.fn(), projectRisk: vi.fn(), workLogDraft: vi.fn(), schedulePreview: vi.fn(), scheduleCommit: vi.fn() },
}))
// 建单成功后会刷新甘特图数据，这里不关心结果，避免真实请求
vi.mock('@/api', () => ({
  projectApi: { list: vi.fn() },
  taskApi: { list: vi.fn(), listAll: vi.fn() },
  ganttApi: { getData: vi.fn().mockResolvedValue({ code: 0, message: 'success', data: { tasks: [], links: [], milestones: [] } }) },
  memberApi: { list: vi.fn(), roles: vi.fn() },
  workLogApi: { list: vi.fn(), listByTask: vi.fn() },
}))

const ok = <T,>(data: T) => ({ code: 0, message: 'success', data })
const flush = () => new Promise((resolve) => setTimeout(resolve, 0))
const project = (projectId: string) => ({
  id: projectId,
  projectId,
  name: `项目 ${projectId}`,
  status: 'ACTIVE' as const,
  createdAt: '',
  updatedAt: '',
})
const answer = (sessionId: string, text = '当前项目共 3 项任务，未完成 2 项。') => ({
  sessionId,
  answer: text,
  mode: 'rules' as const,
  sources: [{ taskId: 'TT-1', label: 'TT-1 任务一' }],
})
const errorWithStatus = (status: number, message = '失败') =>
  Object.assign(new Error(message), { status })

async function setup(role: 'admin' | 'member' | 'viewer' = 'member', capabilities = { workLogDraft: true, projectRisk: true, decompose: true, schedule: true, copilot: true }) {
  vi.mocked(aiApi.capabilities).mockResolvedValue(ok(capabilities))
  const auth = useAuthStore()
  auth.setUser({ token: 't', memberId: 'm1', nickname: '甲', role: role === 'admin' ? 'admin' : 'user' })
  const projects = useProjectStore()
  projects.projects = [project('P1'), project('P2')]
  projects.selectProject('P1')
  if (role !== 'admin') {
    auth.setProjectRoles({ P1: role, P2: role })
    auth.setProjectRole(role, 'P1')
  }
  const store = useAiAssistantStore()
  await flush()
  return { store, auth, projects }
}

beforeEach(() => {
  setActivePinia(createPinia())
  vi.resetAllMocks()
  push.mockResolvedValue(undefined)
  localStorage.clear()
  clearWorklogPrefill()
})

describe('意图识别', () => {
  it('建单关键词与多行编号列表都识别为建单', () => {
    expect(detectIntent('把下面 3 条需求拆成任务')).toBe('draft')
    expect(detectIntent('1. 登录页改版\n2. 新增导出\n3. 修复告警')).toBe('draft')
    expect(detectIntent('- 一\n- 二')).toBe('draft')
  })
  it('其余能力按关键词判断，默认为问答', () => {
    expect(detectIntent('当前项目有哪些风险？')).toBe('risk')
    expect(detectIntent('套打要多久')).toBe('estimate')
    expect(detectIntent('生成今天的工作日志草稿')).toBe('worklog')
    expect(detectIntent('为未分配的任务推荐负责人')).toBe('schedule')
    expect(detectIntent('这个项目现在怎么样？')).toBe('qa')
  })
})

describe('AI 助手 store', () => {
  it('can() 与服务端权限一致：成员可建单不可排程，只读成员仅问答类，未选项目或开关关闭时全不可用', async () => {
    const { store, auth, projects } = await setup('member')
    expect(store.can('draft')).toBe(true)
    expect(store.can('worklog')).toBe(true)
    expect(store.can('qa')).toBe(true)
    expect(store.can('schedule')).toBe(false)
    expect(store.available).toBe(true)

    auth.setProjectRoles({ P1: 'viewer', P2: 'viewer' })
    auth.setProjectRole('viewer', 'P1')
    expect(store.can('draft')).toBe(false)
    expect(store.can('worklog')).toBe(false)
    expect(store.can('qa')).toBe(true)
    expect(store.can('risk')).toBe(true)

    projects.selectProject('')
    expect(store.can('qa')).toBe(false)
    expect(store.pendingCount).toBe(0)
  })

  it('全部能力关闭时不显示悬浮钮，任一开启即显示', async () => {
    const off = { workLogDraft: false, projectRisk: false, decompose: false, schedule: false, copilot: false }
    const { store } = await setup('member', off)
    expect(store.available).toBe(false)
    expect(store.can('qa')).toBe(false)
    setActivePinia(createPinia())
    await setup('member', { ...off, projectRisk: true })
    expect(useAiAssistantStore().available).toBe(true)
  })

  it('建议卡按路由排序，最多四张，只读成员看不到建单、日志草稿和排程', async () => {
    const { store, auth } = await setup('member')
    expect(store.suggestions('gantt').map((s) => s.key)).toEqual(['risk', 'qa', 'draft', 'worklog'])
    expect(store.suggestions('worklog').map((s) => s.key)).toEqual(['worklog', 'qa', 'risk', 'draft'])
    expect(store.suggestions('kanban').map((s) => s.key)[0]).toBe('draft')

    auth.setProjectRoles({ P1: 'viewer', P2: 'viewer' })
    auth.setProjectRole('viewer', 'P1')
    const keys = store.suggestions('gantt').map((s) => s.key)
    expect(keys).toEqual(['risk', 'qa', 'estimate', 'done'])
    expect(store.welcomeText).toBe('可以问答、查风险、查工时参考。所有结果都只读，不会改动项目。')
  })

  it('对话按项目隔离，切换项目后各自保留消息与会话', async () => {
    const { store, projects } = await setup('member')
    const first = vi.mocked(aiWorkspaceApi.askStream)
    first.mockImplementation(async (_p, _q, sessionId, _s, _st, onText) => {
      onText('第一行')
      return ok(answer(sessionId || 's1'))
    })
    store.setText('这个项目现在怎么样？')
    store.send()
    await flush()
    expect(store.currentChat.messages.map((m) => m.role)).toEqual(['user', 'assistant'])
    expect(store.currentChat.messages[1].text).toBe('当前项目共 3 项任务，未完成 2 项。')
    expect(store.currentChat.sessionId).toBe('s1')

    projects.selectProject('P2')
    expect(store.currentChat.messages).toHaveLength(0)
    expect(store.hasConversation).toBe(false)

    projects.selectProject('P1')
    expect(store.currentChat.messages).toHaveLength(2)
    expect(store.currentChat.sessionId).toBe('s1')
    // 第二次提问带上已有会话
    store.setText('还有呢')
    store.send()
    await flush()
    expect(first).toHaveBeenLastCalledWith('P1', '还有呢', 's1', expect.any(AbortSignal), expect.any(Function), expect.any(Function))
  })

  it('服务端会话 404 时不带会话重试，并提示之前的会话已过期', async () => {
    const { store } = await setup('member')
    const ask = vi.mocked(aiWorkspaceApi.askStream)
    ask.mockImplementation(async (_p, _q, sessionId) => {
      if (sessionId) throw errorWithStatus(404, '会话不可用')
      return ok(answer('s2', '新会话的回答'))
    })
    store.chats.P1.sessionId = 'old'
    store.setText('概况')
    store.send()
    await flush()
    const roles = store.currentChat.messages.map((m) => m.role)
    expect(roles).toEqual(['system', 'user', 'assistant'])
    expect(store.currentChat.messages[0].text).toContain('之前的会话已过期')
    expect(store.currentChat.messages[2].text).toBe('新会话的回答')
    expect(store.currentChat.sessionId).toBe('s2')
    expect(store.busy).toBe(false)
  })

  it('停止生成后保留已收到的文字并标为已停止', async () => {
    const { store } = await setup('member')
    vi.mocked(aiWorkspaceApi.askStream).mockImplementation(
      (_p, _q, _s, signal, _st, onText) =>
        new Promise((_, reject) => {
          onText('已收到的一段')
          signal.addEventListener('abort', () => reject(new Error('aborted')))
        }),
    )
    store.setText('概况')
    store.send()
    await flush()
    expect(store.busy).toBe(true)
    store.stop()
    await flush()
    expect(store.busy).toBe(false)
    const last = store.currentChat.messages.at(-1)!
    expect(last.pending).toBe(false)
    expect(last.text).toBe('已收到的一段')
  })

  it('没有权限的能力被拦截，不发起请求', async () => {
    const { store } = await setup('viewer')
    store.setMode('draft')
    store.setText('1. 一\n2. 二')
    store.send()
    await flush()
    expect(aiWorkspaceApi.decompose).not.toHaveBeenCalled()
    const last = store.currentChat.messages.at(-1)!
    expect(last.error).toBe(true)
    expect(last.text).toContain('没有权限')
  })

  it('新对话清空消息并删除服务端会话，关闭面板再打开对话仍在', async () => {
    const { store } = await setup('member')
    vi.mocked(aiWorkspaceApi.askStream).mockResolvedValue(ok(answer('s9')))
    vi.mocked(aiWorkspaceApi.deleteSession).mockResolvedValue(ok(true))
    store.setText('概况')
    store.send()
    await flush()
    store.closePanel()
    store.openPanel()
    expect(store.currentChat.messages).toHaveLength(2)
    store.newConversation()
    await flush()
    expect(aiWorkspaceApi.deleteSession).toHaveBeenCalledWith('P1', 's9', expect.any(AbortSignal))
    expect(store.currentChat.messages).toHaveLength(0)
    expect(store.currentChat.sessionId).toBeUndefined()
  })

  it('退出登录后清空全部对话', async () => {
    const { store, auth } = await setup('member')
    vi.mocked(aiWorkspaceApi.askStream).mockResolvedValue(ok(answer('s1')))
    store.setText('概况')
    store.send()
    await flush()
    expect(store.currentChat.messages).toHaveLength(2)
    store.openPanel()
    auth.clearSession()
    expect(store.chats).toEqual({})
    expect(store.open).toBe(false)
    expect(store.available).toBe(false)
  })

  describe('建单卡片', () => {
    const draft = (draftId = 'd1', minutes = 15) => ({
      draftId,
      expiresAt: new Date(Date.now() + minutes * 60000).toISOString(),
      mode: 'rules' as const,
      tasks: [
        { tempId: 't1', title: '任务一', priority: 'MEDIUM' as const },
        { tempId: 't2', title: '任务二', dependsOnTempIds: ['t1'] },
      ],
    })

    async function preview(store: ReturnType<typeof useAiAssistantStore>, draftId = 'd1') {
      vi.mocked(aiWorkspaceApi.decompose).mockResolvedValue(ok(draft(draftId)))
      store.setMode('draft')
      store.setText('1. 任务一\n2. 任务二')
      store.send()
      await flush()
      return store.currentChat.messages.at(-1)!
    }

    it('先出预览卡片，确认后置为已创建并刷新任务，同时放弃其余待确认预览', async () => {
      const { store } = await setup('member')
      const first = await preview(store, 'd1')
      expect(aiWorkspaceApi.decompose).toHaveBeenCalledWith('P1', '1. 任务一\n2. 任务二', expect.any(AbortSignal))
      expect(first.card).toMatchObject({ type: 'draft', status: 'pending' })
      expect(store.pendingCount).toBe(1)
      await preview(store, 'd2')
      expect(store.pendingCount).toBe(2)

      vi.mocked(aiWorkspaceApi.commit).mockResolvedValue(ok({ taskIds: ['TT-1', 'TT-2'] }))
      const fetchTasks = vi.spyOn(useTaskStore(), 'fetchTasks').mockResolvedValue(undefined)
      const applied = vi.fn()
      window.addEventListener('task-updated', applied)
      await store.commitDraft(first.id)
      expect(aiWorkspaceApi.commit).toHaveBeenCalledWith('d1', expect.any(AbortSignal))
      expect(first.card).toMatchObject({ type: 'draft', status: 'committed', taskIds: ['TT-1', 'TT-2'] })
      expect(first.text).toBe('已创建 2 项任务。')
      expect(fetchTasks).toHaveBeenCalledWith('P1')
      expect(applied).toHaveBeenCalledTimes(1)
      window.removeEventListener('task-updated', applied)
      const second = store.currentChat.messages.at(-1)!
      expect(second.card).toMatchObject({ type: 'draft', status: 'expired' })
      expect(store.pendingCount).toBe(0)
      // 已创建的卡片不能重复提交
      await store.commitDraft(first.id)
      expect(aiWorkspaceApi.commit).toHaveBeenCalledTimes(1)
    })

    it('提交返回 409 时卡片失效并显示服务端原因', async () => {
      const { store } = await setup('member')
      const message = await preview(store)
      vi.mocked(aiWorkspaceApi.commit).mockRejectedValue(errorWithStatus(409, '项目已有变更，请重新生成预览'))
      await store.commitDraft(message.id)
      expect(message.card).toMatchObject({ status: 'expired', reason: '项目已有变更，请重新生成预览' })
      expect(store.pendingCount).toBe(0)
    })

    it('提交结果不确定时保留预览，要求用同一预览核对而不是重新建单', async () => {
      const { store } = await setup('member')
      const message = await preview(store)
      vi.mocked(aiWorkspaceApi.commit).mockRejectedValue(new Error('Network Error'))
      await store.commitDraft(message.id)
      expect(message.card).toMatchObject({ status: 'uncertain', error: '未能确认提交结果。请用同一预览重试，不要重新创建。' })
      expect(store.pendingCount).toBe(1)
      vi.mocked(aiWorkspaceApi.commit).mockResolvedValue(ok({ taskIds: ['TT-1'] }))
      await store.commitDraft(message.id)
      expect(message.card).toMatchObject({ status: 'committed' })
      expect(aiWorkspaceApi.commit).toHaveBeenCalledTimes(2)
    })

    it('超过有效期后卡片自动失效，放弃后同样失效且不能再确认', async () => {
      vi.useFakeTimers()
      try {
        vi.mocked(aiApi.capabilities).mockResolvedValue(ok({ workLogDraft: true, projectRisk: true, decompose: true, schedule: true, copilot: true }))
        const auth = useAuthStore()
        auth.setUser({ token: 't', memberId: 'm1', nickname: '甲', role: 'user' })
        const projects = useProjectStore()
        projects.projects = [project('P1')]
        projects.selectProject('P1')
        auth.setProjectRoles({ P1: 'owner' })
        const store = useAiAssistantStore()
        await vi.advanceTimersByTimeAsync(0)
        vi.mocked(aiWorkspaceApi.decompose).mockResolvedValue(ok(draft('d1', 1)))
        store.setMode('draft')
        store.setText('1. 任务一')
        store.send()
        await vi.advanceTimersByTimeAsync(0)
        expect(store.pendingCount).toBe(1)
        await vi.advanceTimersByTimeAsync(60 * 1000)
        expect(store.pendingCount).toBe(0)
        const card = store.currentChat.messages.at(-1)!.card
        expect(card).toMatchObject({ status: 'expired' })
        expect(card?.type === 'draft' && card.reason).toContain('有效期')
      } finally {
        vi.useRealTimers()
      }
    })
  })

  it('commitTaskDraft 对各类失败分类', async () => {
    vi.mocked(aiWorkspaceApi.commit).mockRejectedValueOnce(errorWithStatus(410, '预览已过期'))
    expect(await commitTaskDraft('d')).toEqual({ ok: false, kind: 'expired', message: '预览已过期' })
    vi.mocked(aiWorkspaceApi.commit).mockRejectedValueOnce(errorWithStatus(429, 'busy'))
    expect((await commitTaskDraft('d')).ok).toBe(false)
    vi.mocked(aiWorkspaceApi.commit).mockResolvedValueOnce(ok({} as never))
    expect(await commitTaskDraft('d')).toEqual({
      ok: false,
      kind: 'uncertain',
      message: '未能确认提交结果。请用同一预览重试，不要重新创建。',
    })
  })

  it('风险、日志草稿、工时分别调用对应接口并生成卡片', async () => {
    const { store } = await setup('member')
    vi.mocked(aiApi.projectRisk).mockResolvedValue(
      ok({ projectId: 'P1', asOf: '2026-12-17', items: [{ kind: 'OVERDUE', level: 'HIGH', title: '任务已逾期', detail: '「任务一」', taskId: 'TT-1' }] }),
    )
    vi.mocked(aiApi.workLogDraft).mockResolvedValue(
      ok({ mode: 'rules' as const, todayDone: '做了 A', tomorrowPlan: '做 B', blockedReason: '', sources: [{ kind: 'task_history', label: 'TT-1 更新' }] }),
    )
    vi.mocked(aiWorkspaceApi.estimate).mockResolvedValue(
      ok({ samples: 4, medianHours: 12, lowHours: 8, highHours: 16, sources: [{ taskId: 'TT-9', label: '参考任务' }] }),
    )
    useTaskStore().tasks = [{ id: 1, taskId: 'TT-5', projectId: 'P1', title: '套打', status: 'TODO', priority: 'MEDIUM', progress: 0, createdAt: '', updatedAt: '' }]

    store.run('risk')
    await flush()
    expect(aiApi.projectRisk).toHaveBeenCalledWith('P1', expect.any(AbortSignal))
    const risk = store.currentChat.messages.at(-1)!
    expect(risk.card).toMatchObject({ type: 'risk', items: [{ taskId: 'TT-1' }] })
    expect(risk.sources).toBeUndefined()

    store.run('worklog')
    await flush()
    expect(aiApi.workLogDraft).toHaveBeenCalledWith(expect.objectContaining({ projectId: 'P1' }), expect.any(AbortSignal))
    const worklog = store.currentChat.messages.at(-1)!
    expect(worklog.card).toMatchObject({ type: 'worklog', draft: { mode: 'rules' } })

    store.run('estimate')
    await flush()
    const last = store.currentChat.messages.at(-1)!
    expect(last.card).toMatchObject({ type: 'estimate' })
    store.fillWorklog(worklog.id)
    await flush()
    expect(push).toHaveBeenCalledWith('/worklog')

    await store.pickEstimate(last.id, 'TT-5')
    const card = last.card!
    expect(aiWorkspaceApi.estimate).toHaveBeenCalledWith('P1', 'TT-5', expect.any(AbortSignal))
    expect(card.type === 'estimate' && card.result?.medianHours).toBe(12)
    expect(card.type === 'estimate' && card.title).toBe('套打')
    expect(last.text).toContain('套打')
    expect(store.busy).toBe(false)
  })

  it('日志草稿跳转时把内容交给工作日志页，只填空白字段', async () => {
    const applied: unknown[] = []
    const { unmount } = mountPrefillConsumer(applied)
    const { store } = await setup('member')
    vi.mocked(aiApi.workLogDraft).mockResolvedValue(
      ok({ mode: 'rules' as const, todayDone: '今日', tomorrowPlan: '明日', blockedReason: '阻碍', sources: [] }),
    )
    store.run('worklog')
    await flush()
    await store.fillWorklog(store.currentChat.messages.at(-1)!.id)
    expect(applied).toEqual([{ logDate: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/), todayProgress: '今日', tomorrowPlan: '明日', blockers: '阻碍' }])
    unmount()
  })
})

// 在组件外验证 useWorklogPrefill 的交接行为
function mountPrefillConsumer(applied: unknown[]) {
  const host = document.createElement('div')
  document.body.appendChild(host)
  const app = createApp(
    defineComponent({
      setup() {
        useWorklogPrefill((prefill) => {
          applied.push(prefill)
        })
        return () => h('div')
      },
    }),
  )
  app.mount(host)
  return { unmount: () => app.unmount() }
}
