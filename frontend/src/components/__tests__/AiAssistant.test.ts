// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { nextTick } from 'vue'
import AiAssistant from '../AiAssistant.vue'
import { useAiAssistantStore } from '@/stores/aiAssistant'
import { useAuthStore, useProjectStore, useTaskStore, useGanttStore } from '@/stores'
import { aiWorkspaceApi } from '@/api/aiWorkspace'
import { aiApi, type AiCapabilities, type DelayImpactPreview, type DelayComparePreview } from '@/api/ai'

import { ElDatePicker } from 'element-plus'
import type { Task } from '@/types'
import type { DelayMitigationOptions, DelayMitigationPreview } from '@/api/ai'
import type { WeeklyReportPreview } from '@/api/ai'

const push = vi.fn().mockResolvedValue(undefined)
vi.mock('vue-router', () => ({
  useRouter: () => ({ push, currentRoute: { value: { path: '/gantt', name: 'gantt' } } }),
  useRoute: () => ({ path: '/gantt', name: 'gantt' }),
}))
vi.mock('@/api/aiWorkspace', () => ({
  aiWorkspaceApi: {
    askStream: vi.fn(),
    decompose: vi.fn(),
    commit: vi.fn(),
    deleteSession: vi.fn(),
    estimate: vi.fn(),
  },
}))
vi.mock('@/api/ai', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/ai')>()),
  aiApi: {
    capabilities: vi.fn(),
    projectRisk: vi.fn(),
    workLogDraft: vi.fn(),
    schedulePreview: vi.fn(),
    scheduleCommit: vi.fn(),
    taskUpdatePreview: vi.fn(),
    taskUpdateCommit: vi.fn(),
    weeklyReportPreview: vi.fn(),
    delayImpactPreview: vi.fn(),
    delayComparePreview: vi.fn(),
    delayMitigationOptions: vi.fn(),
    delayMitigationPreview: vi.fn(),
  },
}))
vi.mock('element-plus', async (importOriginal) => ({
  ...(await importOriginal<typeof import('element-plus')>()),
  ElMessage: { success: vi.fn(), warning: vi.fn(), error: vi.fn() },
}))

const ok = <T>(data: T) => ({ code: 0, message: 'success', data })
const allOn = {
  workLogDraft: true,
  projectRisk: true,
  decompose: true,
  schedule: true,
  copilot: true,
  taskUpdate: false,
}
const answer = {
  sessionId: 's1',
  answer: '当前项目阻塞任务：1 项。',
  mode: 'rules' as const,
  sources: [{ taskId: 'TT-1', label: 'TT-1 任务一' }],
}

let host: HTMLElement
let wrapper: VueWrapper | undefined

async function setup(role: 'admin' | 'owner' | 'viewer' = 'owner', capabilities: AiCapabilities = allOn) {
  vi.mocked(aiApi.capabilities).mockResolvedValue(ok(capabilities))
  const auth = useAuthStore()
  auth.setUser({ token: 't', memberId: 'm1', nickname: '甲', role: role === 'admin' ? 'admin' : 'user' })
  const projects = useProjectStore()
  projects.projects = [
    { id: 'P1', projectId: 'P1', name: 'ELN v3.10.0', status: 'ACTIVE', createdAt: '', updatedAt: '' },
    { id: 'P2', projectId: 'P2', name: 'LIMS v12.1', status: 'ACTIVE', createdAt: '', updatedAt: '' },
  ]
  projects.selectProject('P1')
  if (role !== 'admin') {
    auth.setProjectRoles({ P1: role, P2: role })
    auth.setProjectRole(role, 'P1')
  }
  wrapper = mount(AiAssistant, { attachTo: host, global: { stubs: { HubIcon: true } } })
  await flushPromises()
  await nextTick()
  return { wrapper, store: useAiAssistantStore(), projects }
}

async function openPanel() {
  await wrapper!.find('.ai-fab').trigger('click')
  await nextTick()
  await nextTick()
  expect(wrapper!.find('.ai-panel').exists()).toBe(true)
}

function escape() {
  const event = new KeyboardEvent('keydown', { key: 'Escape', cancelable: true, bubbles: true })
  window.dispatchEvent(event)
  return event
}
const inputValue = () => (wrapper!.find('textarea.ai-input').element as unknown as { value: string }).value
const suggestionKeys = () => wrapper!.findAll('.ai-suggest').map((button) => button.text())

beforeEach(() => {
  setActivePinia(createPinia())
  vi.resetAllMocks()
  localStorage.clear()
  // happy-dom 没有布局，补一个只看 display 的 offsetParent，供焦点陷阱判断可见性
  Object.defineProperty(HTMLElement.prototype, 'offsetParent', {
    configurable: true,
    get(this: HTMLElement) {
      return this.style.display === 'none' ? null : document.body
    },
  })
  host = document.createElement('div')
  document.body.appendChild(host)
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  host.remove()
  document.querySelectorAll('.cmd-overlay').forEach((el) => el.remove())
})

describe('AiAssistant 悬浮钮与面板', () => {
  it('能力全部关闭时不显示悬浮钮；任一开启即显示，打开面板后隐藏并在关闭后恢复', async () => {
    const off = { workLogDraft: false, projectRisk: false, decompose: false, schedule: false, copilot: false }
    const { wrapper } = await setup('viewer', off)
    await nextTick()
    expect(wrapper.find('.ai-fab').isVisible()).toBe(false)

    vi.mocked(aiApi.capabilities).mockResolvedValue(ok({ ...off, projectRisk: true }))
    useAuthStore().setUser({ token: 't2', memberId: 'm2', nickname: '甲', role: 'user' })
    await flushPromises()
    await nextTick()
    expect(useAiAssistantStore().available).toBe(true)
    expect(wrapper.find('.ai-fab').isVisible()).toBe(true)

    await openPanel()
    expect(wrapper.find('.ai-fab').isVisible()).toBe(false)
    expect(wrapper.find('.ai-welcome').exists()).toBe(true)

    escape()
    await flushPromises()
    await nextTick()
    expect(wrapper.find('.ai-panel').exists()).toBe(false)
    expect(wrapper.find('.ai-fab').isVisible()).toBe(true)
  })

  it('打开后焦点在输入框；ESC 关闭面板并把焦点还给悬浮钮；命令面板等遮罩打开时不响应 ESC', async () => {
    const { wrapper } = await setup()
    await openPanel()
    const input = wrapper.find('textarea.ai-input').element
    expect(document.activeElement).toBe(input)

    const overlay = document.createElement('div')
    overlay.className = 'cmd-overlay'
    document.body.appendChild(overlay)
    escape()
    await nextTick()
    expect(wrapper.find('.ai-panel').exists()).toBe(true)
    overlay.remove()

    const event = escape()
    expect(event.defaultPrevented).toBe(true)
    await flushPromises()
    await nextTick()
    expect(wrapper.find('.ai-panel').exists()).toBe(false)
    expect(document.activeElement).toBe(wrapper.find('.ai-fab').element)
  })

  it('Enter 发送，Shift+Enter 换行，输入法组合中不发送；发送后出现用户消息和带依据的回复', async () => {
    let release!: () => void
    vi.mocked(aiWorkspaceApi.askStream).mockImplementation(
      (_p, _q, sessionId, _s, _st, onText) =>
        new Promise((resolve) => {
          release = () => {
            onText('当前项目阻塞任务：1 项。')
            resolve(ok({ ...answer, sessionId: sessionId || 's1' }))
          }
        }),
    )
    const { wrapper, store } = await setup()
    await openPanel()
    const textarea = wrapper.find('textarea.ai-input')

    await textarea.setValue('哪些任务阻塞了？')
    expect(wrapper.find('.ai-pill.accent').exists()).toBe(false)
    await textarea.trigger('keydown', { key: 'Enter', shiftKey: true })
    await textarea.trigger('keydown', { key: 'Enter', isComposing: true, keyCode: 229 })
    expect(store.currentChat.messages).toHaveLength(0)

    await textarea.trigger('keydown', { key: 'Enter' })
    expect(store.busy).toBe(true)
    expect(wrapper.find('.ai-send').text()).toBe('停止')
    release()
    await flushPromises()
    await nextTick()

    expect(store.currentChat.messages.map((m) => m.role)).toEqual(['user', 'assistant'])
    const bubbles = wrapper.findAll('.ai-bubble').map((el) => el.text())
    expect(bubbles[0]).toBe('哪些任务阻塞了？')
    expect(bubbles[1]).toBe('当前项目阻塞任务：1 项。')
    expect(wrapper.find('.ai-source').text()).toBe('TT-1 任务一')
    expect(wrapper.find('.ai-send').text()).toBe('发送')

    const opened = vi.fn()
    window.addEventListener('cmd-open-task', opened)
    await wrapper.find('.ai-source').trigger('click')
    expect(opened).toHaveBeenCalledTimes(1)
    window.removeEventListener('cmd-open-task', opened)
  })

  it('自动识别只改模式标签：输入建单内容时提示「将按建单处理」', async () => {
    const { wrapper } = await setup()
    await openPanel()
    const textarea = wrapper.find('textarea.ai-input')
    expect(wrapper.find('.ai-composer-row .ai-pill').text()).toBe('自动识别')
    await textarea.setValue('1. 登录页改版\n2. 新增导出')
    expect(wrapper.find('.ai-composer-row .ai-pill').text()).toBe('将按「建单」处理')
    expect(wrapper.find('.ai-composer-row .ai-pill.accent').exists()).toBe(true)
  })

  it('建议卡随路由变化，只读成员看不到建单、日志草稿和排程；全部项目时建议卡禁用并可选择项目', async () => {
    const { wrapper, store, projects } = await setup('viewer')
    await openPanel()
    const keys = store.suggestions('gantt').map((s) => s.key)
    expect(keys).toEqual(['risk', 'qa', 'estimate', 'done'])
    expect(suggestionKeys().join()).not.toMatch(/建单|日志草稿|负责人/)
    expect(wrapper.find('.ai-welcome p').text()).toContain('所有结果都只读')

    projects.selectProject('')
    await nextTick()
    expect(wrapper.findAll('.ai-suggest').every((button) => button.attributes('disabled') !== undefined)).toBe(true)
    expect(wrapper.find('.ai-pick-project').exists()).toBe(true)
    expect(wrapper.find('.ai-welcome p').text()).toContain('选择项目后')
  })

  it('能力目录：打开后焦点在返回按钮，ESC 先关闭目录再关闭面板，目录里能看到各能力状态', async () => {
    const { wrapper, store } = await setup()
    await openPanel()
    await wrapper.find('[data-ai-catalog]').trigger('click')
    await nextTick()
    expect(store.catalogOpen).toBe(true)
    expect(wrapper.find('.ai-sheet').exists()).toBe(true)
    expect(document.activeElement).toBe(wrapper.find('.ai-sheet .ai-card-btn').element)
    const states = wrapper.findAll('.ai-cap .ai-tag').map((el) => el.text())
    expect(states).toContain('写入需确认')
    expect(states).toContain('可用')

    escape()
    await nextTick()
    expect(store.catalogOpen).toBe(false)
    expect(store.open).toBe(true)
    expect(document.activeElement).toBe(wrapper.find('[data-ai-catalog]').element)

    escape()
    await nextTick()
    expect(store.open).toBe(false)
  })

  it('Tab 在面板内循环，不会跑到面板外', async () => {
    const { wrapper } = await setup()
    await openPanel()
    const panel = wrapper.find('.ai-panel')
    const focusable = panel.findAll('button, textarea, select')
    const first = focusable[0].element as HTMLElement
    const last = focusable.at(-1)!.element as HTMLElement
    last.focus()
    await panel.trigger('keydown', { key: 'Tab' })
    expect(document.activeElement).toBe(first)
    await panel.trigger('keydown', { key: 'Tab', shiftKey: true })
    expect(document.activeElement).toBe(last)
  })

  it('建单：发送后出预览卡片，点确认才提交，提交后卡片变为已创建并列出任务编号', async () => {
    vi.mocked(aiWorkspaceApi.decompose).mockResolvedValue(
      ok({
        draftId: 'd1',
        expiresAt: new Date(Date.now() + 15 * 60000).toISOString(),
        mode: 'rules' as const,
        tasks: [
          { tempId: 't1', title: '任务一', priority: 'HIGH' as const },
          { tempId: 't2', title: '任务二', dependsOnTempIds: ['t1'] },
        ],
      }),
    )
    vi.mocked(aiWorkspaceApi.commit).mockResolvedValue(ok({ taskIds: ['TT-20261217-001', 'TT-20261217-002'] }))
    const { wrapper, store } = await setup()
    await openPanel()
    await wrapper
      .findAll('.ai-suggest')
      .find((button) => button.text().includes('拆成任务'))!
      .trigger('click')
    expect(inputValue()).toContain('快捷填报')
    await wrapper.find('textarea.ai-input').trigger('keydown', { key: 'Enter' })
    await flushPromises()
    await nextTick()

    const card = wrapper.find('.ai-card')
    expect(card.text()).toContain('任务预览 · 2 项')
    expect(card.text()).toContain('完成前置任务后开始：任务一')
    expect(card.text()).toContain('本次没有使用模型')
    // 面板打开时悬浮钮隐藏，但角标按待确认数渲染
    expect(wrapper.find('.fab-badge').exists()).toBe(true)
    expect(aiWorkspaceApi.commit).not.toHaveBeenCalled()
    expect(store.pendingCount).toBe(1)

    const commitButton = wrapper.findAll('.ai-card-btn').find((button) => button.text().includes('确认创建 2 项'))!
    await commitButton.trigger('click')
    await flushPromises()
    await nextTick()
    expect(aiWorkspaceApi.commit).toHaveBeenCalledWith('d1', expect.any(AbortSignal))
    expect(wrapper.find('.ai-card').text()).toContain('已创建 2 项任务')
    expect(wrapper.findAll('.ai-card .ai-source').map((el) => el.text())).toEqual([
      'TT-20261217-001',
      'TT-20261217-002',
    ])
    expect(store.pendingCount).toBe(0)
    expect(wrapper.find('.fab-badge').exists()).toBe(false)
  })

  it('放弃预览后卡片失效且不再计入待确认', async () => {
    vi.mocked(aiWorkspaceApi.decompose).mockResolvedValue(
      ok({
        draftId: 'd1',
        expiresAt: new Date(Date.now() + 15 * 60000).toISOString(),
        mode: 'model' as const,
        tasks: [{ tempId: 't1', title: '任务一' }],
      }),
    )
    const { wrapper, store } = await setup()
    await openPanel()
    store.setMode('draft')
    store.setText('1. 任务一')
    store.send()
    await flushPromises()
    await nextTick()
    expect(store.pendingCount).toBe(1)
    await wrapper
      .findAll('.ai-card-btn')
      .find((button) => button.text() === '放弃')!
      .trigger('click')
    expect(store.pendingCount).toBe(0)
    expect(wrapper.find('.ai-card').text()).toContain('你放弃了这份预览')
    expect(wrapper.find('.ai-card').text()).toContain('重新生成')
  })
})

describe('明确选择更新已有任务', () => {
  const input = () => wrapper!.get('textarea[aria-label="更新指令"]')
  const button = (name: string) => wrapper!.findAll('button').find((b) => b.text() === name)!
  const enterUpdate = async () => {
    await openPanel()
    await button('更新任务').trigger('click')
    await flushPromises()
  }
  const fullPreview = () => ({
    candidates: [],
    draftId: 'UPDATE-1',
    expiresAt: new Date(Date.now() + 120000).toISOString(),
    task: { taskId: 'TT-1', title: '合成任务甲' },
    changes: [{ field: 'progress' as const, before: 25, after: 60 }],
  })
  const typeAndPreview = async () => {
    await input().setValue('合成任务甲进度 60%')
    await wrapper!.get('.ai-task-update form').trigger('submit')
    await flushPromises()
  }

  it('缺少开关、只读用户以及未选择项目不显示更新入口', async () => {
    const { store, projects } = await setup('viewer', { ...allOn, taskUpdate: true })
    await openPanel()
    expect(button('更新任务')).toBeUndefined()
    expect(store.openTaskUpdate({ taskId: 'TT-1', title: '合成任务甲' })).toBe(false)
    useAuthStore().setProjectRoles({ P1: 'owner', P2: 'owner' })
    projects.selectProject('')
    await nextTick()
    expect(button('更新任务')).toBeUndefined()
  })

  it('旧后端无开关时隐藏入口，普通聊天不触发更新预览', async () => {
    await setup('owner', { workLogDraft: true, projectRisk: true, decompose: true, schedule: true, copilot: true })
    await openPanel()
    expect(button('更新任务')).toBeUndefined()
    await wrapper!.get('textarea.ai-input').setValue('把合成任务甲进度更新至 60%')
    await wrapper!.get('button[aria-label="发送"]').trigger('click')
    expect(aiApi.taskUpdatePreview).not.toHaveBeenCalled()
    expect(aiApi.taskUpdateCommit).not.toHaveBeenCalled()
  })

  it('候选再次选择产生预览，确认一次写入并刷新当前项目', async () => {
    await setup('owner', { ...allOn, taskUpdate: true })
    const tasks = vi.spyOn(useTaskStore(), 'fetchTasks').mockResolvedValue(undefined)
    const gantt = vi.spyOn(useGanttStore(), 'fetchGanttData').mockResolvedValue(undefined)
    vi.mocked(aiApi.taskUpdatePreview)
      .mockResolvedValueOnce(
        ok({
          candidates: [
            { taskId: 'TT-1', title: '合成任务甲' },
            { taskId: 'TT-2', title: '合成任务乙' },
          ],
        }),
      )
      .mockResolvedValueOnce(ok(fullPreview()))
    let resolve!: (v: ReturnType<typeof ok<{ draftId: string; taskId: string; projectId: string }>>) => void
    vi.mocked(aiApi.taskUpdateCommit).mockImplementationOnce(
      () =>
        new Promise((r) => {
          resolve = r
        }),
    )
    await enterUpdate()
    await typeAndPreview()
    expect(wrapper!.text()).toContain('选择要更新的任务')
    expect(aiApi.taskUpdateCommit).not.toHaveBeenCalled()
    await button('合成任务甲 · TT-1').trigger('click')
    await flushPromises()
    expect(aiApi.taskUpdatePreview).toHaveBeenLastCalledWith(
      { projectId: 'P1', text: '合成任务甲进度 60%', taskId: 'TT-1' },
      expect.any(AbortSignal),
    )
    expect(wrapper!.text()).toContain('25%')
    expect(wrapper!.text()).toContain('60%')
    const confirm = button('确认更新任务')
    await Promise.all([confirm.trigger('click'), confirm.trigger('click')])
    expect(aiApi.taskUpdateCommit).toHaveBeenCalledExactlyOnceWith('UPDATE-1')
    resolve(ok({ draftId: 'UPDATE-1', taskId: 'TT-1', projectId: 'P1' }))
    await flushPromises()
    expect(wrapper!.text()).toContain('已更新「合成任务甲」')
    expect(tasks).toHaveBeenCalledWith('P1')
    expect(gantt).toHaveBeenCalledWith('P1')
  })

  it('绑定详情中的任务，改动指令撤销旧预览，409 后必须重做预览', async () => {
    const { store } = await setup('owner', { ...allOn, taskUpdate: true })
    vi.mocked(aiApi.taskUpdatePreview).mockResolvedValue(ok(fullPreview()))
    vi.mocked(aiApi.taskUpdateCommit).mockRejectedValue(Object.assign(new Error('changed'), { status: 409 }))
    expect(store.openTaskUpdate({ taskId: 'TT-1', title: '合成任务甲' })).toBe(true)
    await nextTick()
    await typeAndPreview()
    expect(aiApi.taskUpdatePreview).toHaveBeenLastCalledWith(
      expect.objectContaining({ taskId: 'TT-1', projectId: 'P1' }),
      expect.any(AbortSignal),
    )
    await input().setValue('更正：进度 60%')
    expect(button('确认更新任务')).toBeUndefined()
    await wrapper!.get('.ai-task-update form').trigger('submit')
    await flushPromises()
    await button('确认更新任务').trigger('click')
    await flushPromises()
    expect(wrapper!.text()).toContain('任务已被修改')
    expect(button('确认更新任务')).toBeUndefined()
  })

  it('过期预览不能提交，取消不写入', async () => {
    await setup('owner', { ...allOn, taskUpdate: true })
    vi.mocked(aiApi.taskUpdatePreview).mockResolvedValue(
      ok({ ...fullPreview(), expiresAt: new Date(Date.now() - 1).toISOString() }),
    )
    await enterUpdate()
    await typeAndPreview()
    expect((button('确认更新任务').element as HTMLButtonElement).disabled).toBe(true)
    await button('取消预览').trigger('click')
    expect(wrapper!.text()).toContain('已取消预览，没有更新任务')
    expect(aiApi.taskUpdateCommit).not.toHaveBeenCalled()
  })

  it('提交结果不确定时须用同一预览核对，跨项目后仍提醒先核实', async () => {
    const { store, projects } = await setup('owner', { ...allOn, taskUpdate: true })
    vi.mocked(aiApi.taskUpdatePreview).mockResolvedValue(ok(fullPreview()))
    vi.mocked(aiApi.taskUpdateCommit).mockRejectedValue(new Error('connection interrupted'))
    await enterUpdate()
    await typeAndPreview()
    await button('确认更新任务').trigger('click')
    await flushPromises()
    expect(wrapper!.text()).toContain('暂时无法确认结果')
    expect((button('返回聊天').element as HTMLButtonElement).disabled).toBe(true)
    store.closePanel()
    expect(store.open).toBe(true)
    await button('重试确认同一预览').trigger('click')
    await flushPromises()
    expect(vi.mocked(aiApi.taskUpdateCommit).mock.calls).toEqual([['UPDATE-1'], ['UPDATE-1']])
    projects.selectProject('P2')
    projects.selectProject('P1')
    await nextTick()
    await button('更新任务').trigger('click')
    expect(wrapper!.text()).toContain('先核对上次更新结果')
    expect(wrapper!.find('textarea[aria-label="更新指令"]').exists()).toBe(false)
    await button('我已核对，继续').trigger('click')
    expect(wrapper!.find('textarea[aria-label="更新指令"]').exists()).toBe(true)
  })

  it('切换项目中止旧预览，迟到结果不会装入新项目', async () => {
    const { projects } = await setup('owner', { ...allOn, taskUpdate: true })
    let finish!: () => void
    vi.mocked(aiApi.taskUpdatePreview).mockImplementationOnce(
      () =>
        new Promise((r) => {
          finish = () => r(ok(fullPreview()))
        }),
    )
    await enterUpdate()
    await input().setValue('合成任务甲进度 60%')
    await wrapper!.get('.ai-task-update form').trigger('submit')
    const signal = vi.mocked(aiApi.taskUpdatePreview).mock.calls[0][1]
    projects.selectProject('P2')
    await nextTick()
    expect(signal.aborted).toBe(true)
    finish()
    await flushPromises()
    expect(wrapper!.find('.ai-task-update').exists()).toBe(false)
    await button('更新任务').trigger('click')
    expect((input().element as HTMLTextAreaElement).value).toBe('')
    expect(button('确认更新任务')).toBeUndefined()
  })
})


describe('项目周报只读预览', () => {
  const off = { workLogDraft: false, projectRisk: false, decompose: false, schedule: false, copilot: false }
  const weekly = { ...off, weeklyReport: true }
  const makeReport = (weekStart: string, audience: 'team' | 'leadership' = 'team'): WeeklyReportPreview => ({
    projectId: 'P1',
    projectName: 'ELN',
    weekStart,
    weekEnd: '2026-11-22',
    previousWeekStart: '2026-11-09',
    audience,
    markdown: '# 项目周报\n\n完成 1 项',
    sections: [{
      key: 'delivered',
      title: '本周交付',
      items: [{ taskId: 'TT-1', title: '<img src=x> 交付任务', detail: '<script>不执行</script>' }],
    }],
    warnings: ['当前状态无法还原历史快照。'],
    comparison: { delivered: 1, previousDelivered: 2 },
  })
  const button = (label: string) => wrapper!.findAll('button').find((b) => b.text() === label)!
  const submit = () => wrapper!.get('form.weekly-controls').trigger('submit')
  const openWeekly = async () => {
    await openPanel()
    await button('项目周报').trigger('click')
    await nextTick()
  }
  const setWeek = async (iso: string) => {
    wrapper!.getComponent(ElDatePicker).vm.$emit('update:modelValue', iso)
    await nextTick()
  }

  it('未开通能力、未选择项目、没有项目查看权限时不显示入口', async () => {
    const { store, projects } = await setup('viewer', weekly)
    expect(store.available).toBe(true)
    projects.selectProject('')
    expect(store.available).toBe(false)
    projects.selectProject('P1')
    const auth = useAuthStore()
    auth.setProjectRoles({})
    auth.setProjectRole('', 'P1')
    expect(store.canWeeklyReport).toBe(false)
    expect(store.openWeeklyReport()).toBe(false)
    expect(aiApi.weeklyReportPreview).not.toHaveBeenCalled()
  })

  it('旧后端未返回周报能力时不显示周报入口', async () => {
    const { store } = await setup('owner', allOn)
    await openPanel()
    expect(store.weeklyReportEnabled).toBe(false)
    expect(button('项目周报')).toBeUndefined()
  })

  it('查看者可选周预览并手动复制；任务依据安全显示且只打开原有详情', async () => {
    await setup('viewer', weekly)
    await openWeekly()
    expect(aiApi.weeklyReportPreview).not.toHaveBeenCalled()
    await setWeek('2026-11-17')
    expect(button('生成周报预览').attributes('disabled')).toBeDefined()
    await submit()
    expect(aiApi.weeklyReportPreview).not.toHaveBeenCalled()
    await setWeek('2099-01-05')
    await submit()
    expect(aiApi.weeklyReportPreview).not.toHaveBeenCalled()
    await setWeek('2026-11-16')
    vi.mocked(aiApi.weeklyReportPreview).mockResolvedValue(ok(makeReport('2026-11-16')))
    await submit()
    await flushPromises()
    expect(aiApi.weeklyReportPreview).toHaveBeenCalledWith({
      projectId: 'P1', weekStart: '2026-11-16', audience: 'team',
    }, expect.any(AbortSignal))
    expect(wrapper!.get('details.weekly-disclosure').attributes('open')).toBeUndefined()
    expect(wrapper!.get('details.weekly-disclosure').text()).toContain('当前状态无法还原历史快照。')
    const evidence = wrapper!.get('button[aria-label="查看任务：<img src=x> 交付任务"]')
    expect(evidence.text()).toBe('<img src=x> 交付任务')
    expect(wrapper!.find('.weekly-evidence img').exists()).toBe(false)
    expect(wrapper!.find('.weekly-evidence script').exists()).toBe(false)
    const onOpen = vi.fn()
    window.addEventListener('cmd-open-task', onOpen, { once: true })
    await evidence.trigger('click')
    expect(onOpen.mock.calls[0]?.[0].detail).toEqual({ taskId: 'TT-1', manual: false, noticeProjectId: 'P1' })
    const writeText = vi.spyOn(navigator.clipboard, 'writeText').mockResolvedValue()
    try {
      expect(writeText).not.toHaveBeenCalled()
      await wrapper!.get('textarea#weekly-draft').setValue('修改后的草稿')
      await button('复制周报').trigger('click')
      await flushPromises()
      expect(writeText).toHaveBeenCalledExactlyOnceWith('修改后的草稿')
    } finally {
      writeText.mockRestore()
    }
    expect(aiApi.taskUpdateCommit).not.toHaveBeenCalled()
    expect(aiWorkspaceApi.commit).not.toHaveBeenCalled()
  })

  it('切换对象会取消在途结果并要求新预览；关闭时丢弃未保存草稿', async () => {
    await setup('owner', weekly)
    await openWeekly()
    await setWeek('2026-11-16')
    let resolve!: (result: ReturnType<typeof ok<WeeklyReportPreview>>) => void
    vi.mocked(aiApi.weeklyReportPreview).mockImplementationOnce(() => new Promise((r) => { resolve = r }))
    await submit()
    await submit()
    expect(aiApi.weeklyReportPreview).toHaveBeenCalledTimes(1)
    const leadership = wrapper!.findAll('#weekly-audience ~ [role=radiogroup] label').find((item) => item.text() === '管理层')!
    await leadership.get<HTMLInputElement>('input[type=radio]').setValue(true)
    expect(vi.mocked(aiApi.weeklyReportPreview).mock.calls[0]![1].aborted).toBe(true)
    resolve(ok(makeReport('2026-11-16')))
    await flushPromises()
    expect(wrapper!.find('textarea#weekly-draft').exists()).toBe(false)
    vi.mocked(aiApi.weeklyReportPreview).mockResolvedValue(ok(makeReport('2026-11-16', 'leadership')))
    await submit()
    await flushPromises()
    expect(aiApi.weeklyReportPreview).toHaveBeenLastCalledWith({
      projectId: 'P1', weekStart: '2026-11-16', audience: 'leadership',
    }, expect.any(AbortSignal))
    expect(wrapper!.find('textarea#weekly-draft').exists()).toBe(true)
    await button('返回聊天').trigger('click')
    await button('项目周报').trigger('click')
    expect(wrapper!.find('textarea#weekly-draft').exists()).toBe(false)
  })

  it('切换项目会取消请求，不把旧项目结果带到新项目', async () => {
    const { store, projects } = await setup('viewer', weekly)
    await openWeekly()
    await setWeek('2026-11-16')
    let resolve!: (result: ReturnType<typeof ok<WeeklyReportPreview>>) => void
    vi.mocked(aiApi.weeklyReportPreview).mockImplementation(() => new Promise((r) => { resolve = r }))
    await submit()
    projects.selectProject('P2')
    expect(vi.mocked(aiApi.weeklyReportPreview).mock.calls[0]![1].aborted).toBe(true)
    resolve(ok(makeReport('2026-11-16')))
    await flushPromises()
    expect(store.weeklyReportOpen).toBe(false)
    await button('项目周报').trigger('click')
    expect(wrapper!.text()).toContain('LIMS v12.1 · 周一至周日')
    expect(wrapper!.find('textarea#weekly-draft').exists()).toBe(false)
  })
})

describe('延期推演只读预览', () => {
  const off = { workLogDraft: false, projectRisk: false, decompose: false, schedule: false, copilot: false }
  const delay = { ...off, delayImpact: true }
  const createTask = (taskId: string, title: string, projectId = 'P1', status: Task['status'] = 'TODO'): Task => ({
    id: taskId, taskId, title, projectId, progress: 0, status, priority: 'MEDIUM', createdAt: '', updatedAt: '',
  })
  const response = (days = 2): DelayImpactPreview => ({
    projectId: 'P1', delayWorkdays: days,
    source: { taskId: 'TT-1', title: '设计交接', originalStart: null, originalEnd: '2026-11-16', projectedStart: null, projectedEnd: '2026-11-18' },
    affected: [
      { taskId: 'TT-2', title: '<img src=x> 联调', originalStart: '2026-11-17', originalEnd: '2026-11-18',
        projectedStart: '2026-11-19', projectedEnd: '2026-11-20', delayWorkdays: 2, viaTaskIds: ['TT-1'] },
    ],
    milestones: [{ taskId: 'TT-3', title: '发布目标', targetDate: '2026-11-19', projectedDate: '2026-11-20', delayWorkdays: 1 }],
    warnings: ['检测到不完整的任务计划。'],
  })
  const button = (label: string) => wrapper!.findAll('button').find((b) => b.text() === label)!
  const submit = () => wrapper!.get('form.delay-controls').trigger('submit')
  const openDelay = async () => {
    useTaskStore().tasks = [
      createTask('TT-1', '设计交接'), createTask('TT-2', '<img src=x> 联调'), createTask('TT-3', '发布目标'),
      createTask('TT-4', '已完成', 'P1', 'DONE'), createTask('TT-5', '其他项目', 'P2'),
    ]
    await openPanel()
    await button('延期推演').trigger('click')
  }
  const selectTask = async (id: string) => {
    wrapper!.getComponent({ name: 'ElSelect' }).vm.$emit('update:modelValue', id)
    await nextTick()
  }
  const selectDays = async (value: number | undefined) => {
    wrapper!.getComponent({ name: 'ElInputNumber' }).vm.$emit('update:modelValue', value)
    await nextTick()
  }

  it('旧后端未开启能力时不显示入口；未选项目也不请求', async () => {
    const { store } = await setup('viewer', allOn)
    await openPanel()
    expect(button('延期推演')).toBeUndefined()
    expect(store.openDelayImpact()).toBe(false)
    expect(aiApi.delayImpactPreview).not.toHaveBeenCalled()
  })

  it('查看者只对当前项目未完成任务生成预览并打开只读依据，不调用写接口', async () => {
    const { projects, store } = await setup('viewer', delay)
    projects.selectProject('')
    expect(store.available).toBe(false)
    projects.selectProject('P1')
    await openDelay()
    await submit()
    await selectTask('TT-4')
    await submit()
    await selectTask('TT-5')
    await submit()
    expect(aiApi.delayImpactPreview).not.toHaveBeenCalled()
    await selectTask('TT-1')
    await selectDays(2)
    vi.mocked(aiApi.delayImpactPreview).mockResolvedValue(ok(response()))
    await submit()
    await flushPromises()
    expect(aiApi.delayImpactPreview).toHaveBeenCalledExactlyOnceWith({
      projectId: 'P1', taskId: 'TT-1', delayWorkdays: 2,
    }, expect.any(AbortSignal))
    expect(wrapper!.text()).toContain('未设置 → 未设置')
    expect(wrapper!.text()).toContain('2026-11-16 → 2026-11-18')
    expect(wrapper!.text()).toContain('目标日：2026-11-19 · 推演日期：2026-11-20')
    expect(wrapper!.text()).toContain('依赖：设计交接')
    expect(wrapper!.text()).toContain('检测到不完整的任务计划。')
    const evidence = wrapper!.get('button[aria-label="查看任务：<img src=x> 联调"]')
    expect(evidence.text()).toBe('<img src=x> 联调')
    expect(wrapper!.find('.delay-impact img').exists()).toBe(false)
    const onOpen = vi.fn()
    window.addEventListener('cmd-open-task', onOpen, { once: true })
    await evidence.trigger('click')
    expect(onOpen.mock.calls[0]?.[0].detail).toEqual({ taskId: 'TT-2', manual: false, noticeProjectId: 'P1' })
    expect(aiApi.taskUpdateCommit).not.toHaveBeenCalled()
    expect(aiWorkspaceApi.commit).not.toHaveBeenCalled()
  })

  it('只提交 1 至 30 的整数并如实呈现未发现影响和警告', async () => {
    await setup('viewer', delay)
    await openDelay()
    await selectTask('TT-1')
    for (const days of [0, 31, 1.5, undefined]) {
      await selectDays(days)
      expect(button('生成延期预览').attributes('disabled')).toBeDefined()
      await submit()
    }
    expect(aiApi.delayImpactPreview).not.toHaveBeenCalled()
    for (const days of [1, 30]) {
      await selectDays(days)
      vi.mocked(aiApi.delayImpactPreview).mockResolvedValue(ok({ ...response(days), affected: [], milestones: [] }))
      await submit()
      await flushPromises()
      expect(aiApi.delayImpactPreview).toHaveBeenLastCalledWith({
        projectId: 'P1', taskId: 'TT-1', delayWorkdays: days,
      }, expect.any(AbortSignal))
    }
    expect(wrapper!.text()).toContain('未发现需要推迟的下游任务')
    expect(wrapper!.text()).toContain('未发现会超过固定目标的里程碑')
    expect(wrapper!.text()).toContain('检测到不完整的任务计划。')
  })

  it('切换天数、任务、项目或撤回查看权限后中止旧请求，不显示旧结果', async () => {
    const { projects, store } = await setup('viewer', delay)
    await openDelay()
    await selectTask('TT-1')
    const changes = [
      () => selectDays(2),
      () => selectTask('TT-2'),
      () => projects.selectProject('P2'),
    ]
    for (const change of changes) {
      let resolve!: (result: ReturnType<typeof ok<DelayImpactPreview>>) => void
      vi.mocked(aiApi.delayImpactPreview).mockImplementationOnce(() => new Promise((r) => { resolve = r }))
      await submit()
      const last = vi.mocked(aiApi.delayImpactPreview).mock.lastCall!
      await change()
      expect(last[1].aborted).toBe(true)
      resolve(ok(response(last[0].delayWorkdays)))
      await flushPromises()
      expect(wrapper!.find('.delay-result').exists()).toBe(false)
    }
    expect(store.delayImpactOpen).toBe(false)
    projects.selectProject('P1')
    await button('延期推演').trigger('click')
    await selectTask('TT-1')
    vi.mocked(aiApi.delayImpactPreview).mockImplementationOnce(() => new Promise(() => {}))
    await submit()
    const last = vi.mocked(aiApi.delayImpactPreview).mock.lastCall!
    const auth = useAuthStore()
    auth.setProjectRoles({})
    auth.setProjectRole('', 'P1')
    expect(last[1].aborted).toBe(true)
    expect(store.delayImpactOpen).toBe(false)
  })

  it('显示后端循环依赖拒绝原因并忽略不匹配的回执', async () => {
    await setup('owner', delay)
    await openDelay()
    await selectTask('TT-1')
    vi.mocked(aiApi.delayImpactPreview).mockRejectedValueOnce(Object.assign(new Error('存在循环依赖，无法推演。'), { status: 422 }))
    await submit()
    await flushPromises()
    expect(wrapper!.get('.delay-error').text()).toBe('存在循环依赖，无法推演。')
    vi.mocked(aiApi.delayImpactPreview).mockResolvedValueOnce(ok({ ...response(1), projectId: 'P2' }))
    await submit()
    await flushPromises()
    expect(wrapper!.get('.delay-error').text()).toContain('与当前选择不一致')
    expect(wrapper!.find('.delay-result').exists()).toBe(false)
  })
})

describe('延期方案对比', () => {
  const delay = {
    workLogDraft: false, projectRisk: false, decompose: false, schedule: false, copilot: false, delayImpact: true,
  }
  const enabled = { ...delay, delayCompare: true }
  const makeTask = (taskId: string, title: string, projectId: string): Task => ({
    id: taskId, taskId, title, projectId, progress: 20, status: 'IN_PROGRESS',
    priority: 'MEDIUM', createdAt: '', updatedAt: '',
  })
  const scenario = (days: number, end: string): DelayImpactPreview => ({
    projectId: 'P1',
    delayWorkdays: days,
    source: { taskId: 'TT-1', title: '设计交接', originalStart: null, originalEnd: '2026-11-16', projectedStart: null, projectedEnd: end },
    affected: [
      { taskId: 'TT-2', title: '<img src=x> 交付', originalStart: '2026-11-17', originalEnd: '2026-11-18',
        projectedStart: end, projectedEnd: end, delayWorkdays: days, viaTaskIds: ['TT-1'] },
    ],
    milestones: days > 2 ? [{ taskId: 'TT-3', title: '上线', targetDate: '2026-11-18', projectedDate: end, delayWorkdays: 3 }] : [],
    warnings: ['共同限制'],
  })
  const comparison = (reverse = false): DelayComparePreview => {
    const short = scenario(2, '2026-11-18')
    const long = scenario(5, '2026-11-23')
    const [a, b] = reverse ? [long, short] : [short, long]
    return {
      projectId: 'P1', taskId: 'TT-1', scenarioA: a, scenarioB: b,
      changedTasks: [{
        taskId: 'TT-2', title: '<img src=x> 交付', scenarioAEnd: a.source.projectedEnd, scenarioBEnd: b.source.projectedEnd,
        extraWorkdays: reverse ? -3 : 3,
      }],
      changedMilestones: [{
        taskId: 'TT-3', title: '上线', targetDate: '2026-11-18',
        scenarioAProjectedDate: a.source.projectedEnd, scenarioBProjectedDate: b.source.projectedEnd,
        scenarioADelayWorkdays: reverse ? 3 : 0, scenarioBDelayWorkdays: reverse ? 0 : 3,
      }],
      warnings: ['共同限制', '部分下游路径日期缺失。'],
    }
  }
  const button = (label: string) => wrapper!.findAll('button').find((b) => b.text() === label)!
  const submit = () => wrapper!.get('form.delay-controls').trigger('submit')
  const enter = async () => {
    useTaskStore().tasks = [
      makeTask('TT-1', '设计交接', 'P1'),
      makeTask('TT-2', '<img src=x> 交付', 'P1'),
      makeTask('TT-9', '另一个项目', 'P2'),
    ]
    await openPanel()
    await button('延期推演').trigger('click')
    await selectTask('TT-1')
  }
  const selectTask = async (id: string) => {
    wrapper!.getComponent({ name: 'ElSelect' }).vm.$emit('update:modelValue', id)
    await nextTick()
  }
  const setDays = async (index: number, value: number | undefined) => {
    wrapper!.findAllComponents({ name: 'ElInputNumber' })[index]!.vm.$emit('update:modelValue', value)
    await nextTick()
  }

  it('旧后端只保留单方案入口和原请求', async () => {
    await setup('viewer', delay)
    await enter()
    expect(button('对比两个方案')).toBeUndefined()
    vi.mocked(aiApi.delayImpactPreview).mockResolvedValue(ok(scenario(1, '2026-11-17')))
    await submit()
    await flushPromises()
    expect(aiApi.delayImpactPreview).toHaveBeenCalledExactlyOnceWith({ projectId: 'P1', taskId: 'TT-1', delayWorkdays: 1 }, expect.any(AbortSignal))
    expect(aiApi.delayComparePreview).not.toHaveBeenCalled()
    expect(wrapper!.text()).toContain('2026-11-16 → 2026-11-17')
  })

  it('查看者通过显式入口对比反序 A/B，展示差异、去重警告并打开项目依据', async () => {
    await setup('viewer', enabled)
    await enter()
    expect(aiApi.delayComparePreview).not.toHaveBeenCalled()
    await button('对比两个方案').trigger('click')
    await setDays(0, 5)
    await setDays(1, 2)
    vi.mocked(aiApi.delayComparePreview).mockResolvedValue(ok(comparison(true)))
    await submit()
    await flushPromises()
    expect(aiApi.delayComparePreview).toHaveBeenCalledExactlyOnceWith({
      projectId: 'P1', taskId: 'TT-1', delayWorkdaysA: 5, delayWorkdaysB: 2,
    }, expect.any(AbortSignal))
    const overview = wrapper!.get('.delay-compare-summary').text()
    expect(overview).toContain('方案 A · 5 工作日')
    expect(overview).toContain('方案 B · 2 工作日')
    expect(overview).toContain('源任务完成：2026-11-23')
    expect(wrapper!.text()).toContain('B 相对 A：-3 工作日')
    expect(wrapper!.text()).toContain('固定目标日：2026-11-18')
    expect(wrapper!.text()).toContain('未超出目标')
    expect(wrapper!.get('[aria-label="对比限制"]').findAll('li')).toHaveLength(2)
    const evidence = wrapper!.get('button[aria-label="查看任务：<img src=x> 交付"]')
    expect(evidence.text()).toBe('<img src=x> 交付')
    expect(wrapper!.find('.delay-impact img').exists()).toBe(false)
    const onOpen = vi.fn()
    window.addEventListener('cmd-open-task', onOpen, { once: true })
    await evidence.trigger('click')
    expect(onOpen.mock.calls[0]?.[0].detail).toEqual({ taskId: 'TT-2', manual: false, noticeProjectId: 'P1' })
    expect(aiWorkspaceApi.commit).not.toHaveBeenCalled()
    expect(aiApi.taskUpdateCommit).not.toHaveBeenCalled()
    expect(aiApi.delayImpactPreview).not.toHaveBeenCalled()
  })

  it('拒绝相同、非整数及超限值，也不会使用其他项目的任务', async () => {
    await setup('owner', enabled)
    await enter()
    await button('对比两个方案').trigger('click')
    for (const invalid of [0, 31, 2.5, 2, undefined]) {
      await setDays(1, invalid)
      expect(button('生成方案对比').attributes('disabled')).toBeDefined()
      await submit()
    }
    await setDays(0, 1)
    await setDays(1, 30)
    await selectTask('TT-9')
    await submit()
    expect(aiApi.delayComparePreview).not.toHaveBeenCalled()
    await selectTask('TT-1')
    vi.mocked(aiApi.delayComparePreview).mockResolvedValue(ok({
      ...comparison(),
      scenarioA: scenario(1, '2026-11-17'),
      scenarioB: scenario(30, '2026-12-28'),
      changedTasks: [], changedMilestones: [],
    }))
    await submit()
    await flushPromises()
    expect(aiApi.delayComparePreview).toHaveBeenCalledExactlyOnceWith({
      projectId: 'P1', taskId: 'TT-1', delayWorkdaysA: 1, delayWorkdaysB: 30,
    }, expect.any(AbortSignal))
    expect(wrapper!.text()).toContain('未发现下游任务完成日期差异')
    expect(wrapper!.text()).toContain('未发现固定里程碑超期情况的差异')
  })

  it('阻止并发重复提交；参数、模式或项目变更取消请求，不显示旧方案', async () => {
    const { projects, store } = await setup('viewer', enabled)
    await enter()
    await button('对比两个方案').trigger('click')
    const changes = [
      () => setDays(1, 3),
      () => selectTask('TT-2'),
      () => button('单方案推演').trigger('click'),
      () => projects.selectProject('P2'),
    ]
    for (const [index, effect] of changes.entries()) {
      if (index === 3) await button('对比两个方案').trigger('click')
      let resolve!: (x: ReturnType<typeof ok<DelayComparePreview>>) => void
      vi.mocked(aiApi.delayComparePreview).mockImplementationOnce(() => new Promise((r) => { resolve = r }))
      await submit()
      await submit()
      expect(aiApi.delayComparePreview).toHaveBeenCalledTimes(index + 1)
      const [, signal] = vi.mocked(aiApi.delayComparePreview).mock.lastCall!
      await effect()
      expect(signal.aborted).toBe(true)
      resolve(ok(comparison()))
      await flushPromises()
      expect(wrapper!.find('.delay-compare-summary').exists()).toBe(false)
    }
    expect(store.delayImpactOpen).toBe(false)
  })

  it('不显示场景响应顺序与输入不一致的结果，旧接口错误仍可切回单方案', async () => {
    await setup('owner', enabled)
    await enter()
    await button('对比两个方案').trigger('click')
    vi.mocked(aiApi.delayComparePreview).mockResolvedValueOnce(ok(comparison(true)))
    await submit()
    await flushPromises()
    expect(wrapper!.get('.delay-error').text()).toContain('与当前选择不一致')
    expect(wrapper!.find('.delay-compare-summary').exists()).toBe(false)
    vi.mocked(aiApi.delayComparePreview).mockRejectedValueOnce(Object.assign(new Error('当前服务暂不提供方案对比'), { status: 404 }))
    await submit()
    await flushPromises()
    expect(wrapper!.get('.delay-error').text()).toContain('当前服务暂不提供方案对比')
    await button('单方案推演').trigger('click')
    expect(button('生成延期预览').attributes('disabled')).toBeUndefined()
    expect(wrapper!.find('.delay-error').exists()).toBe(false)
  })
})

describe('延期应对只读试算', () => {
  const caps = { ...allOn, delayImpact: true, delayCompare: true, delayMitigation: true }
  const candidates: DelayMitigationOptions = {
    projectId: 'P1', taskId: 'T1',
    tasks: [{ taskId: 'T2', title: '下游联调', assigneeId: 'm1', assigneeName: '林一', remainingHours: 8 }],
    members: [
      { memberId: 'm1', name: '林一', weeklyCapacity: 24 },
      { memberId: 'm2', name: '周二', weeklyCapacity: 30 },
    ],
    warnings: ['仅按项目统计'],
  }
  const result: DelayMitigationPreview = {
    projectId: 'P1', taskId: 'T1', targetTaskId: 'T2', taskTitle: '下游联调',
    originalAssigneeName: '林一', newAssigneeName: '周二', remainingHours: 8,
    baselineEnd: '2026-11-20', mitigatedEnd: '2026-11-18',
    milestones: [{ taskId: 'T3', title: '固定发布', targetDate: '2026-11-19', baselineDate: '2026-11-20', mitigatedDate: '2026-11-18' }],
    loads: [
      { memberId: 'm1', name: '林一', weeklyCapacity: 24, baselineHours: 12, mitigatedHours: 4 },
      { memberId: 'm2', name: '周二', weeklyCapacity: 30, baselineHours: 0, mitigatedHours: 8 },
    ],
    warnings: ['不含其他项目工时'], conclusive: true, windowStart: '2026-11-16', windowEnd: '2026-11-20',
  }
  const button = (label: string) => wrapper!.findAll('button').find((b) => b.text() === label)!
  async function select(index: number, id: string) {
    wrapper!.findAllComponents({ name: 'ElSelect' })[index]!.vm.$emit('update:modelValue', id)
    await nextTick()
  }
  async function enter(openMode: boolean = true) {
    const start: Task = {
      id: 'T1', taskId: 'T1', projectId: 'P1', title: '前置开发', status: 'IN_PROGRESS',
      progress: 20, priority: 'MEDIUM', updatedAt: '', createdAt: '',
    }
    useTaskStore().tasks = [start, { ...start, id: 'T9', taskId: 'T9', title: '另一个起点' }]
    await openPanel()
    await button('延期推演').trigger('click')
    await select(0, 'T1')
    if (openMode) await button('延期应对建议').trigger('click')
  }
  async function chooseChoices() {
    vi.mocked(aiApi.delayMitigationOptions).mockResolvedValue(ok(candidates))
    await button('加载可调整任务').trigger('click')
    await flushPromises()
    await select(1, 'T2')
    await select(2, 'm2')
  }

  it('查看者不显示应对模式，仍可使用对比和单方案', async () => {
    await setup('viewer', caps)
    await enter(false)
    expect(button('延期应对建议')).toBeUndefined()
    expect(button('对比两个方案')).toBeDefined()
    expect(button('生成延期预览')).toBeDefined()
    expect(aiApi.delayMitigationOptions).not.toHaveBeenCalled()
  })

  it('旧后端缺少应对能力时，编辑者只保留原入口', async () => {
    const { delayMitigation: _unused, ...oldCaps } = caps
    await setup('owner', oldCaps)
    await enter(false)
    expect(button('延期应对建议')).toBeUndefined()
    expect(button('生成延期预览')).toBeDefined()
  })

  it('手动选下游任务和不同接手人后才可提交；显示里程碑、区间和容量', async () => {
    await setup('owner', caps)
    await enter()
    expect(aiApi.delayMitigationOptions).not.toHaveBeenCalled()
    await chooseChoices()
    expect(aiApi.delayMitigationOptions).toHaveBeenCalledExactlyOnceWith(
      { projectId: 'P1', taskId: 'T1', delayWorkdays: 1 }, expect.any(AbortSignal),
    )
    await select(2, 'm1')
    expect(button('生成应对预览').attributes('disabled')).toBeDefined()
    await select(2, 'm2')
    vi.mocked(aiApi.delayMitigationPreview).mockResolvedValue(ok(result))
    await button('生成应对预览').trigger('click')
    await flushPromises()
    expect(aiApi.delayMitigationPreview).toHaveBeenCalledExactlyOnceWith({
      projectId: 'P1', taskId: 'T1', delayWorkdays: 1, targetTaskId: 'T2', newAssigneeId: 'm2',
    }, expect.any(AbortSignal))
    expect(wrapper!.text()).toContain('2026-11-20（超过目标）')
    expect(wrapper!.text()).toContain('2026-11-16 至 2026-11-20')
    expect(wrapper!.text()).toContain('0 小时')
    const open = vi.fn()
    window.addEventListener('cmd-open-task', open, { once: true })
    await wrapper!.get('button[aria-label="查看任务：固定发布"]').trigger('click')
    expect(open.mock.calls[0]?.[0].detail).toEqual({ taskId: 'T3', manual: false, noticeProjectId: 'P1' })
    expect(aiApi.taskUpdateCommit).not.toHaveBeenCalled()
    expect(aiApi.delayImpactPreview).not.toHaveBeenCalled()
    expect(aiWorkspaceApi.commit).not.toHaveBeenCalled()
  })

  it('证据不足时保留已知工作量且不将未知显示为零', async () => {
    await setup('owner', caps)
    await enter()
    await chooseChoices()
    vi.mocked(aiApi.delayMitigationPreview).mockResolvedValue(ok({
      ...result, conclusive: false, mitigatedEnd: null, remainingHours: null, milestones: [],
      loads: [{ ...result.loads[1]!, mitigatedHours: null }], windowStart: null, windowEnd: null,
    }))
    await button('生成应对预览').trigger('click')
    await flushPromises()
    const content = wrapper!.get('.mitigation').text()
    expect(content).toContain('证据不足，无法判断')
    expect(content).toContain('剩余工时：未知')
    expect(content).toContain('0 小时')
    expect(content).toContain('暂无足够依据给出里程碑日期')
    expect(content).toContain('比较区间：未知')
  })

  it('切换源任务或权限阻止迟到的选项和试算结果', async () => {
    const { store } = await setup('owner', caps)
    await enter()
    let resolveChoices!: (value: ReturnType<typeof ok<DelayMitigationOptions>>) => void
    vi.mocked(aiApi.delayMitigationOptions).mockImplementationOnce(() => new Promise((resolve) => { resolveChoices = resolve }))
    await button('加载可调整任务').trigger('click')
    const [, signal] = vi.mocked(aiApi.delayMitigationOptions).mock.calls[0]!
    await select(0, 'T9')
    expect(signal.aborted).toBe(true)
    resolveChoices(ok(candidates))
    await flushPromises()
    expect(button('生成应对预览')).toBeUndefined()
    await select(0, 'T1')
    await chooseChoices()
    let resolvePreview!: (value: ReturnType<typeof ok<DelayMitigationPreview>>) => void
    vi.mocked(aiApi.delayMitigationPreview).mockImplementationOnce(() => new Promise((resolve) => { resolvePreview = resolve }))
    await button('生成应对预览').trigger('click')
    const [, previewSignal] = vi.mocked(aiApi.delayMitigationPreview).mock.calls[0]!
    const auth = useAuthStore()
    auth.setProjectRoles({ P1: 'viewer', P2: 'viewer' })
    expect(store.canDelayMitigation).toBe(false)
    expect(previewSignal.aborted).toBe(true)
    resolvePreview(ok(result))
    await flushPromises()
    expect(wrapper!.find('.mitigation-card').exists()).toBe(false)
    expect(button('生成延期预览')).toBeDefined()
  })
})
