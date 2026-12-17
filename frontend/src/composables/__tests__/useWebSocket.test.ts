// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { nextTick } from 'vue'
import { ganttApi, permissionApi, taskApi } from '@/api'

const sockJsUrls: string[] = []
const createdClients: any[] = []

vi.mock('sockjs-client/dist/sockjs', () => ({
  default: vi.fn(function (this: any, url: string) {
    sockJsUrls.push(url)
    return { url, close: vi.fn() }
  }),
}))

vi.mock('@stomp/stompjs', () => ({
  Client: vi.fn().mockImplementation(function (this: any, config: any) {
    const instance = {
      ...config,
      active: false,
      connected: false,
      subscriptions: [] as Array<{ dest: string; cb: (msg: any) => void }>,
      activate: vi.fn(() => {
        instance.active = true
        instance.webSocketFactory?.()
        instance.connected = true
        instance.onConnect?.()
      }),
      deactivate: vi.fn(() => {
        instance.active = false
        instance.connected = false
      }),
      subscribe: vi.fn((dest: string, cb: (msg: any) => void) => {
        const sub = { dest, cb, unsubscribe: vi.fn() }
        instance.subscriptions.push(sub)
        return sub
      }),
    }
    createdClients.push(instance)
    return instance
  }),
}))

import { buildWebSocketUrl, disconnectWebSocket, useWebSocket } from '@/composables/useWebSocket'
import { useAuthStore, useMemberStore, useNotificationStore, useProjectStore, useTaskStore } from '@/stores'

describe('useWebSocket 鉴权 URL 构造与连接生命周期', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    localStorage.clear()
    vi.spyOn(permissionApi, 'getMyRole').mockResolvedValue({ code: 0, message: 'OK', data: 'viewer' })
    vi.spyOn(taskApi, 'get').mockResolvedValue({ code: 0, message: 'OK', data: { title: '补查名称', projectId: 'PRJ-1' } })
    vi.spyOn(ganttApi, 'getData').mockResolvedValue({ code: 0, message: 'OK', data: {} })
    sockJsUrls.length = 0
    createdClients.length = 0
    disconnectWebSocket()
  })

  afterEach(() => {
    vi.restoreAllMocks()
    disconnectWebSocket()
  })

  it('buildWebSocketUrl 仅在有效 Token 时构造带编码参数的路径', () => {
    expect(buildWebSocketUrl('')).toBeNull()
    expect(buildWebSocketUrl('   ')).toBeNull()
    expect(buildWebSocketUrl(null)).toBeNull()
    expect(buildWebSocketUrl('abc.def+1/2=')).toBe('/ws?token=abc.def%2B1%2F2%3D')
    expect(buildWebSocketUrl('tok', '/api/ws/')).toBe('/api/ws?token=tok')
  })

  it('无登录 Token 时不建立 SockJS 连接', () => {
    const { connect, connected } = useWebSocket()
    connect()
    expect(sockJsUrls).toEqual([])
    expect(createdClients).toHaveLength(0)
    expect(connected.value).toBe(false)
  })

  it('带有效 Token 建连并在登出或切换账号时断开/使用新 Token 重连', async () => {
    const auth = useAuthStore()
    const projectStore = useProjectStore()
    const taskStore = useTaskStore()
    const notificationStore = useNotificationStore()

    projectStore.currentProjectId = 'PRJ-1'
    useMemberStore().members = [{ id: 12, memberId: 'member-opaque', nickname: '林舟', role: 'user', createdAt: '' }]
    taskStore.tasks = [{ id: 'T-1', taskId: 'T-1', projectId: 'PRJ-1', title: '原标题', status: 'TODO' } as any]

    auth.setUser({ token: 'tok-user-a', memberId: 'm1', nickname: '甲', role: 'user' })
    auth.setProjectRole('member', 'PRJ-1')
    const { connect, connected } = useWebSocket()
    connect()

    expect(sockJsUrls).toEqual(['/ws?token=tok-user-a'])
    expect(connected.value).toBe(true)

    // 验证接收 TASK_UPDATED 广播
    const sub = createdClients[0].subscriptions.find((s: any) => s.dest === '/topic/project/PRJ-1')
    expect(sub).toBeTruthy()
    sub.cb({
      body: JSON.stringify({
        type: 'TASK_UPDATED',
        payload: { taskId: 'T-1', fields: { status: 'IN_PROGRESS', title: '实时更新标题' }, actor: 'member-opaque' },
      }),
    })
    expect(taskStore.tasks[0].title).toBe('实时更新标题')
    expect(taskStore.tasks[0].status).toBe('IN_PROGRESS')
    expect(notificationStore.notifications[0]?.title).toBe('任务更新')
    expect(notificationStore.notifications[0]).toMatchObject({
      message: '林舟 更新了任务「实时更新标题」',
      task: { taskId: 'T-1', projectId: 'PRJ-1' },
    })
    sub.cb({
      body: JSON.stringify({
        type: 'TASK_UPDATED',
        payload: { taskId: 'opaque-missing', fields: {}, actor: 'unknown-id' },
      }),
    })
    expect(notificationStore.notifications[0]?.message).toBe('有成员 更新了一项任务')
    await vi.waitFor(() => expect(notificationStore.notifications[0]?.message).toBe('有成员 更新了任务「补查名称」'))
    expect(taskApi.get).toHaveBeenCalledWith('opaque-missing')
    sub.cb({
      body: JSON.stringify({
        type: 'TASK_DELETED',
        payload: { taskId: 'T-1', taskTitle: '实时更新标题', actor: 'm1' },
      }),
    })
    expect(notificationStore.notifications[0]).toMatchObject({ message: '甲 删除了任务「实时更新标题」' })
    expect(notificationStore.notifications.find((n) => n.message.startsWith('林舟'))?.task).toBeUndefined()
    expect(new Set(notificationStore.notifications.map((n) => n.id)).size).toBe(3)


    // 切换账号后自动使用新 Token 重新建连
    auth.setUser({ token: 'tok-user-b', memberId: 'm2', nickname: '乙', role: 'admin' })
    await nextTick()
    expect(createdClients[0].reconnectDelay).toBe(0)
    expect(createdClients[0].deactivate).toHaveBeenCalled()
    expect(sockJsUrls[sockJsUrls.length - 1]).toBe('/ws?token=tok-user-b')
    expect(notificationStore.notifications).toHaveLength(0)
    sub.cb({ body: JSON.stringify({ type: 'TASK_UPDATED', payload: { taskId: 'T-1' } }) })
    expect(notificationStore.notifications).toHaveLength(0)

    // 清理登录态后立即断开并停止重连
    auth.clearSession()
    await nextTick()
    const latestClient = createdClients[createdClients.length - 1]
    expect(latestClient.reconnectDelay).toBe(0)
    expect(latestClient.deactivate).toHaveBeenCalled()
    expect(connected.value).toBe(false)
  })
})
