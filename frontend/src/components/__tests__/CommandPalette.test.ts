// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { nextTick } from 'vue'
import CommandPalette from '../CommandPalette.vue'

const pushMock = vi.fn().mockResolvedValue(undefined)

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: pushMock }),
}))

describe('CommandPalette 键盘关闭与焦点行为（R-2）', () => {
  let host: ReturnType<typeof document.createElement>

  beforeEach(() => {
    setActivePinia(createPinia())
    pushMock.mockClear()
    host = document.createElement('div')
    document.body.appendChild(host)
  })

  afterEach(() => {
    host.remove()
  })

  it('回车执行导航时阻止默认行为、不把焦点还给旧按钮，并在跳转后聚焦页面标题', async () => {
    const triggerBtn = document.createElement('button')
    triggerBtn.textContent = '命令面板'
    const triggerClick = vi.fn()
    triggerBtn.addEventListener('click', triggerClick)
    const heading = document.createElement('h1')
    heading.id = 'page-title'
    heading.tabIndex = -1
    host.append(triggerBtn, heading)

    const wrapper = mount(CommandPalette, {
      props: { readonly: false },
      attachTo: host,
      global: { stubs: { HubIcon: true } },
    })

    triggerBtn.focus()
    expect(document.activeElement).toBe(triggerBtn)

    wrapper.vm.open()
    await nextTick()

    const input = wrapper.find('.cmd-input')
    expect(input.exists()).toBe(true)
    await input.setValue('看板')

    const enterEvent = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true })
    input.element.dispatchEvent(enterEvent)
    await nextTick()

    expect(enterEvent.defaultPrevented).toBe(true)
    expect(pushMock).toHaveBeenCalledWith('/kanban')
    expect(wrapper.find('.cmd-overlay').exists()).toBe(false)
    expect(document.activeElement).not.toBe(triggerBtn)
    expect(triggerClick).not.toHaveBeenCalled()

    await new Promise((resolve) => requestAnimationFrame(() => resolve(undefined)))
    expect(document.activeElement).toBe(heading)

    wrapper.unmount()
  })

  it('按 Esc 或点击遮罩取消关闭时仍把焦点还给原输入框', async () => {
    const searchInput = document.createElement('input')
    host.appendChild(searchInput)

    const wrapper = mount(CommandPalette, {
      props: { readonly: false },
      attachTo: host,
      global: { stubs: { HubIcon: true } },
    })

    searchInput.focus()
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'k', metaKey: true, cancelable: true }))
    await nextTick()
    await nextTick()
    expect(wrapper.find('.cmd-overlay').exists()).toBe(true)
    expect(document.activeElement).toBe(wrapper.find('.cmd-input').element)

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', cancelable: true }))
    await nextTick()
    expect(wrapper.find('.cmd-overlay').exists()).toBe(false)
    expect(document.activeElement).toBe(searchInput)

    // 点击遮罩取消同样还焦
    wrapper.vm.open()
    await nextTick()
    await nextTick()
    await wrapper.find('.cmd-overlay').trigger('click')
    await nextTick()
    expect(wrapper.find('.cmd-overlay').exists()).toBe(false)
    expect(document.activeElement).toBe(searchInput)

    wrapper.unmount()
  })

  it('输入 @ai 文字后回车，在「AI 助手」分组里打开助手并带入文字', async () => {
    const wrapper = mount(CommandPalette, {
      props: { readonly: false, canDecompose: true, canAskProject: true },
      attachTo: host,
      global: { stubs: { HubIcon: true } },
    })

    wrapper.vm.open()
    await nextTick()
    const input = wrapper.find('.cmd-input')
    await input.setValue('@ai 修复登录超时')
    expect(wrapper.findAll('.cmd-group-title').map((el) => el.text())).toEqual(['AI 助手'])

    const enterEvent = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true })
    input.element.dispatchEvent(enterEvent)
    await nextTick()

    expect(enterEvent.defaultPrevented).toBe(true)
    expect(wrapper.emitted('open-ai')?.[0]).toEqual(['decompose', '修复登录超时'])
    expect(wrapper.find('.cmd-overlay').exists()).toBe(false)

    wrapper.unmount()
  })
})
