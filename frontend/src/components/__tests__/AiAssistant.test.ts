// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { nextTick } from 'vue'
import AiAssistant from '../AiAssistant.vue'
import { useAiAssistantStore } from '@/stores/aiAssistant'
import { useAuthStore, useProjectStore } from '@/stores'
import { aiWorkspaceApi } from '@/api/aiWorkspace'
import { aiApi } from '@/api/ai'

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
vi.mock('element-plus', async (importOriginal) => ({
  ...(await importOriginal<typeof import('element-plus')>()),
  ElMessage: { success: vi.fn(), warning: vi.fn(), error: vi.fn() },
}))

const ok = <T,>(data: T) => ({ code: 0, message: 'success', data })
const allOn = { workLogDraft: true, projectRisk: true, decompose: true, schedule: true, copilot: true }
const answer = {
  sessionId: 's1',
  answer: '当前项目阻塞任务：1 项。',
  mode: 'rules' as const,
  sources: [{ taskId: 'TT-1', label: 'TT-1 任务一' }],
}

let host: HTMLElement
let wrapper: VueWrapper | undefined

async function setup(role: 'admin' | 'owner' | 'viewer' = 'owner', capabilities = allOn) {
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
    await wrapper.findAll('.ai-suggest').find((button) => button.text().includes('拆成任务'))!.trigger('click')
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
    expect(wrapper.findAll('.ai-card .ai-source').map((el) => el.text())).toEqual(['TT-20261217-001', 'TT-20261217-002'])
    expect(store.pendingCount).toBe(0)
    expect(wrapper.find('.fab-badge').exists()).toBe(false)
  })

  it('放弃预览后卡片失效且不再计入待确认', async () => {
    vi.mocked(aiWorkspaceApi.decompose).mockResolvedValue(
      ok({ draftId: 'd1', expiresAt: new Date(Date.now() + 15 * 60000).toISOString(), mode: 'model' as const, tasks: [{ tempId: 't1', title: '任务一' }] }),
    )
    const { wrapper, store } = await setup()
    await openPanel()
    store.setMode('draft')
    store.setText('1. 任务一')
    store.send()
    await flushPromises()
    await nextTick()
    expect(store.pendingCount).toBe(1)
    await wrapper.findAll('.ai-card-btn').find((button) => button.text() === '放弃')!.trigger('click')
    expect(store.pendingCount).toBe(0)
    expect(wrapper.find('.ai-card').text()).toContain('你放弃了这份预览')
    expect(wrapper.find('.ai-card').text()).toContain('重新生成')
  })
})
