// @vitest-environment happy-dom
import { beforeEach, describe, expect, it, vi } from 'vitest'

const warningMock = vi.fn()
const errorMock = vi.fn()

vi.mock('element-plus', () => ({
  ElMessage: {
    warning: (...args: any[]) => warningMock(...args),
    error: (...args: any[]) => errorMock(...args),
  },
}))

import { handleResponseError, handleResponseSuccess } from '@/api/client'
import { isHandledApiError, registerSessionHandlers, resetSessionGuard } from '@/api/sessionGuard'

describe('HTTP 401 登录态失效拦截与 403 权限兜底提示', () => {
  let clearSessionMock: ReturnType<typeof vi.fn<() => void>>
  let disconnectWsMock: ReturnType<typeof vi.fn<() => void>>
  let navigateLoginMock: ReturnType<typeof vi.fn<() => void>>
  let onLoginPage: boolean

  beforeEach(() => {
    localStorage.clear()
    localStorage.setItem('token', 'stale-jwt')
    localStorage.setItem('memberId', 'm-001')
    localStorage.setItem('nickname', '测试用户')
    localStorage.setItem('role', 'user')
    window.location.hash = '#/gantt'
    warningMock.mockReset()
    errorMock.mockReset()
    resetSessionGuard()

    clearSessionMock = vi.fn<() => void>()
    disconnectWsMock = vi.fn<() => void>()
    navigateLoginMock = vi.fn<() => void>(() => {
      onLoginPage = true
      window.location.hash = '#/login'
    })
    onLoginPage = false

    registerSessionHandlers({
      onClearSession: clearSessionMock,
      onDisconnectWs: disconnectWsMock,
      onNavigateLogin: navigateLoginMock,
      isOnLoginPage: () => onLoginPage,
    })
  })

  it('拦截 HTTP 401：清理登录态、断开 WS、单次中文提示并跳转 #/login', async () => {
    await expect(
      handleResponseError({
        response: { status: 401, data: { code: 401, message: '未登录或登录已过期' } },
      }),
    ).rejects.toThrow('未登录或登录已过期')

    expect(localStorage.getItem('token')).toBeNull()
    expect(localStorage.getItem('memberId')).toBeNull()
    expect(localStorage.getItem('nickname')).toBeNull()
    expect(localStorage.getItem('role')).toBeNull()
    expect(clearSessionMock).toHaveBeenCalledTimes(1)
    expect(disconnectWsMock).toHaveBeenCalledTimes(1)
    expect(warningMock).toHaveBeenCalledTimes(1)
    expect(warningMock).toHaveBeenCalledWith('未登录或登录已过期')
    expect(navigateLoginMock).toHaveBeenCalledTimes(1)
    expect(window.location.hash).toBe('#/login')
  })

  it('拦截业务响应 code === 401 并走同一失效处理链路', async () => {
    let caught: unknown
    try {
      await handleResponseSuccess({
        status: 200,
        data: { code: 401, message: '登录态失效', data: null },
        config: { url: '/tasks/all' },
      } as any)
    } catch (err) {
      caught = err
    }

    expect(caught).toBeInstanceOf(Error)
    expect(isHandledApiError(caught)).toBe(true)
    expect(clearSessionMock).toHaveBeenCalledTimes(1)
    expect(disconnectWsMock).toHaveBeenCalledTimes(1)
    expect(warningMock).toHaveBeenCalledWith('登录态失效')
    expect(navigateLoginMock).toHaveBeenCalledTimes(1)
  })

  it('并发多个 401 响应仅提示一次、跳转一次，避免 toast 风暴', async () => {
    const err = { response: { status: 401, data: { code: 401, message: '未登录或登录已过期' } } }
    await Promise.allSettled([handleResponseError(err), handleResponseError(err), handleResponseError(err)])

    expect(warningMock).toHaveBeenCalledTimes(1)
    expect(navigateLoginMock).toHaveBeenCalledTimes(1)
  })

  it('已在登录页收到 401 不重复提示也不重复跳转', async () => {
    onLoginPage = true
    window.location.hash = '#/login'

    await expect(
      handleResponseError({ response: { status: 401, data: { code: 401, message: '未登录或登录已过期' } } }),
    ).rejects.toThrow('未登录或登录已过期')

    expect(localStorage.getItem('token')).toBeNull()
    expect(disconnectWsMock).toHaveBeenCalledTimes(1)
    expect(warningMock).not.toHaveBeenCalled()
    expect(navigateLoginMock).not.toHaveBeenCalled()
  })

  it('HTTP 403 无 message 时兜底提示「无权限执行此操作」，有 message 时优先展示后端原因', async () => {
    let caughtFallback: unknown
    try {
      await handleResponseError({
        response: { status: 403, data: '' },
        message: 'Request failed with status code 403',
      })
    } catch (err) {
      caughtFallback = err
    }
    expect((caughtFallback as Error).message).toBe('无权限执行此操作')
    expect(isHandledApiError(caughtFallback)).toBe(true)
    expect(errorMock).toHaveBeenCalledWith('无权限执行此操作')

    let caughtBiz: unknown
    try {
      await handleResponseSuccess({
        status: 200,
        data: { code: 403, message: '无权将任务移动至目标项目', data: null },
        config: { url: '/tasks/T-1' },
      } as any)
    } catch (err) {
      caughtBiz = err
    }
    expect((caughtBiz as Error).message).toBe('无权将任务移动至目标项目')
    expect(isHandledApiError(caughtBiz)).toBe(true)
    expect(errorMock).toHaveBeenCalledWith('无权将任务移动至目标项目')
  })
})
