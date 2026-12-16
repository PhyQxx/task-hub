import { ref, watch } from 'vue'
import { Client, type IMessage, type StompSubscription } from '@stomp/stompjs'
import SockJS from 'sockjs-client/dist/sockjs'
import { useAuthStore, useProjectStore, useTaskStore, useGanttStore, useNotificationStore } from '@/stores'
import { registerSessionHandlers } from '@/api/sessionGuard'

const connected = ref(false)
let subscription: StompSubscription | undefined
let stompClient: Client | null = null
let activeToken = ''
let intentionalDisconnect = false
const watchedStores = new WeakSet<object>()

/**
 * 构造带认证 Token 的 SockJS 连接地址；无有效 Token 时返回 null，禁止建连。
 */
export function buildWebSocketUrl(token?: string | null, basePath = '/ws'): string | null {
  const trimmed = (token || '').trim()
  if (!trimmed) return null
  const normalizedBase = basePath.replace(/\/+$/, '') || '/ws'
  const sep = normalizedBase.includes('?') ? '&' : '?'
  return `${normalizedBase}${sep}token=${encodeURIComponent(trimmed)}`
}

/**
 * 立即断开 WebSocket 并停止一切重连（可供 401 拦截器、登出流程直接调用）。
 */
export function disconnectWebSocket() {
  intentionalDisconnect = true
  const client = stompClient
  stompClient = null
  activeToken = ''
  connected.value = false
  if (subscription) {
    try {
      subscription.unsubscribe()
    } catch {
      // ignore
    }
    subscription = undefined
  }
  if (client) {
    client.reconnectDelay = 0
    if (client.active) {
      void client.deactivate()
    }
  }
}

registerSessionHandlers({
  onDisconnectWs: disconnectWebSocket,
})

export function useWebSocket() {
  const authStore = useAuthStore()
  const projectStore = useProjectStore()
  const taskStore = useTaskStore()
  const ganttStore = useGanttStore()
  const notificationStore = useNotificationStore()

  function getCurrentToken(): string {
    return (authStore.token || localStorage.getItem('token') || '').trim()
  }

  function connect() {
    const token = getCurrentToken()
    const wsUrl = buildWebSocketUrl(token)
    if (!wsUrl) {
      disconnectWebSocket()
      return
    }

    if (stompClient?.active) {
      if (activeToken === token) return
      // 账号切换或重新登录后 token 变化，先断开旧连接再以最新 token 建连
      disconnectWebSocket()
    }

    intentionalDisconnect = false
    activeToken = token
    let connectedOnce = false

    const client = new Client({
      webSocketFactory: () => {
        const latestToken = getCurrentToken()
        const latestUrl = buildWebSocketUrl(latestToken)
        if (!latestUrl) {
          disconnectWebSocket()
          // 返回已关闭的最小 stub，避免未登录状态下发起无 token 请求
          return { close() {} } as any
        }
        activeToken = latestToken
        return new SockJS(latestUrl)
      },
      reconnectDelay: 5000,
      onConnect: () => {
        if (stompClient !== client) return
        connectedOnce = true
        subscription = undefined
        connected.value = true
        const pid = projectStore.currentProjectId
        if (pid) subscribeProject(pid)
      },
      onDisconnect: () => {
        if (stompClient !== client) return
        connected.value = false
      },
      onWebSocketClose: () => {
        if (stompClient !== client) return
        connected.value = false
        if (intentionalDisconnect) return
        const latestToken = getCurrentToken()
        if (!latestToken) {
          disconnectWebSocket()
          return
        }
        // 首次握手即失败（如停用/删除/过期导致 /ws/info 返回 401）时校验登录态，避免 401 重连风暴
        if (!connectedOnce) {
          void authStore.fetchMe()
        }
      },
      onStompError: () => {
        if (stompClient !== client) return
        connected.value = false
        if (!getCurrentToken()) {
          disconnectWebSocket()
        } else {
          void authStore.fetchMe()
        }
      },
    })

    stompClient = client
    client.activate()
  }

  function disconnect() {
    disconnectWebSocket()
  }

  function subscribeProject(projectId: string) {
    if (!stompClient?.connected) return
    subscription?.unsubscribe()
    subscription = undefined
    if (!projectId) return
    subscription = stompClient.subscribe(`/topic/project/${projectId}`, (message: IMessage) => {
      const msg = JSON.parse(message.body)
      handleMessage(msg)
    })
  }

  function handleMessage(msg: { type: string; payload: any }) {
    switch (msg.type) {
      case 'TASK_CREATED':
        if (msg.payload?.task) {
          taskStore.tasks.push(msg.payload.task)
          ganttStore.fetchGanttData(projectStore.currentProjectId || '')
          notificationStore.addNotification({
            type: 'task_created',
            title: '新任务创建',
            message: `${msg.payload.actor || '某人'} 创建了任务「${msg.payload.task.title || ''}」`,
            projectId: msg.payload.task.projectId,
          })
        }
        break
      case 'TASK_UPDATED':
        if (msg.payload?.taskId) {
          const idx = taskStore.tasks.findIndex((t: any) => (t.taskId || t.id) === msg.payload.taskId)
          if (idx !== -1 && msg.payload.fields) {
            taskStore.tasks[idx] = { ...taskStore.tasks[idx], ...msg.payload.fields }
          }
          if (msg.payload.fields?.workLogUpdated || msg.payload.fields?.milestoneCreated) {
            ganttStore.fetchGanttData(projectStore.currentProjectId || '')
          }
          notificationStore.addNotification({
            type: msg.payload.fields?.status ? 'status_change' : 'task_updated',
            title: '任务更新',
            message: `${msg.payload.actor || '某人'} 更新了任务 ${msg.payload.taskId}`,
            projectId: projectStore.currentProjectId,
          })
        }
        break
      case 'TASK_DELETED':
        if (msg.payload?.taskId) {
          taskStore.tasks = taskStore.tasks.filter((t: any) => (t.taskId || t.id) !== msg.payload.taskId)
          ganttStore.fetchGanttData(projectStore.currentProjectId || '')
          notificationStore.addNotification({
            type: 'task_deleted',
            title: '任务删除',
            message: `${msg.payload.actor || '某人'} 删除了任务 ${msg.payload.taskId}`,
            projectId: projectStore.currentProjectId,
          })
        }
        break
    }
  }

  if (!watchedStores.has(authStore)) {
    watchedStores.add(authStore)
    watch(
      () => projectStore.currentProjectId,
      (newPid) => {
        if (stompClient?.connected) {
          subscribeProject(newPid)
        }
      },
    )
    watch(
      () => authStore.token,
      (newToken) => {
        if (!newToken) {
          disconnectWebSocket()
        } else if (activeToken && newToken !== activeToken) {
          connect()
        }
      },
    )
  }

  return { connected, connect, disconnect }
}
