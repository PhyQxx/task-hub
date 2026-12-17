import { ref, watch } from 'vue'
import { Client, type IMessage, type StompSubscription } from '@stomp/stompjs'
import SockJS from 'sockjs-client/dist/sockjs'
import { useAuthStore, useProjectStore, useTaskStore, useGanttStore, useNotificationStore, useMemberStore } from '@/stores'
import { permissionApi, taskApi } from '@/api'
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
  const memberStore = useMemberStore()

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
    const role = authStore.projectRoles[projectId]
    if (!projectId || (!authStore.isAdmin && !['owner', 'member', 'viewer'].includes(role))) return
    const client = stompClient
    subscription = client.subscribe(`/topic/project/${projectId}`, (message: IMessage) => {
      if (stompClient !== client || projectStore.currentProjectId !== projectId || activeToken !== getCurrentToken()) return
      const msg = JSON.parse(message.body)
      handleMessage(msg, projectId)
    })
  }

  const label = (value: unknown) => (typeof value === 'string' ? value.trim() : '')
  const taskKey = (task: { taskId?: string; id: string | number }) => String(task.taskId || task.id)

  const pendingTitles = new Map<string, Promise<string>>()
  function resolveTitle(taskId: string, projectId: string): Promise<string> {
    const token = getCurrentToken()
    const key = JSON.stringify([token, projectId, taskId])
    const existing = pendingTitles.get(key)
    if (existing) return existing
    const lookup = (async () => {
      const role = authStore.isAdmin ? 'owner' : (await permissionApi.getMyRole(encodeURIComponent(projectId))).data
      if (getCurrentToken() !== token || !['owner', 'member', 'viewer'].includes(role)) return ''
      const { data } = await taskApi.get(encodeURIComponent(taskId))
      return getCurrentToken() === token && String(data?.projectId) === projectId ? label(data?.title) : ''
    })().catch(() => '').finally(() => pendingTitles.delete(key))
    pendingTitles.set(key, lookup)
    return lookup
  }

  function handleMessage(msg: { type: string; payload: any }, projectId: string) {
    const payload = msg.payload
    if (!payload) return
    const actorId = label(payload.actor)
    const actor =
      label(payload.actorName) ||
      (actorId && actorId === authStore.memberId ? label(authStore.nickname) : '') ||
      label(memberStore.members.find((member) => member.memberId === actorId)?.nickname) ||
      (actorId === 'system' ? '系统' : '有成员')
    const fields = payload.fields || {}
    const taskId = label(payload.taskId) || label(payload.task?.taskId)
    if (!taskId && !payload.task) return

    if (taskId.startsWith('milestone:')) {
      if (msg.type !== 'TASK_UPDATED' && msg.type !== 'TASK_DELETED') return
      const deleted = msg.type === 'TASK_DELETED'
      ganttStore.fetchGanttData(projectId)
      notificationStore.addNotification({
        type: deleted ? 'milestone_deleted' : 'milestone_created',
        title: deleted ? '里程碑删除' : '新里程碑',
        message: `${actor} ${deleted ? '删除了' : '创建了'}${label(fields.name) ? `里程碑「${label(fields.name)}」` : '一个里程碑'}`,
        projectId,
      })
      return
    }

    const knownTask = taskStore.tasks.find((task) => taskKey(task) === taskId && String(task.projectId) === projectId)
    const title =
      label(payload.task?.title) ||
      label(fields.title) ||
      label(payload.taskTitle) ||
      label(knownTask?.title) ||
      label(ganttStore.ganttData.tasks.find((task) => String(task.id) === taskId)?.text)
    const formatTask = (name: string) => (name ? `任务「${name}」` : '一项任务')
    const taskLabel = formatTask(title)
    const target = taskId ? { taskId, projectId } : undefined
    switch (msg.type) {
      case 'TASK_CREATED':
        if (!payload.task) break
        taskStore.tasks.push(payload.task)
        ganttStore.fetchGanttData(projectId)
        notificationStore.addNotification({
          type: 'task_created',
          title: '新任务创建',
          message: `${actor} 创建了${taskLabel}`,
          projectId,
          task: target,
        })
        break
      case 'TASK_UPDATED': {
        const index = knownTask ? taskStore.tasks.indexOf(knownTask) : -1
        if (index !== -1) taskStore.tasks[index] = { ...taskStore.tasks[index]!, ...fields }
        if (fields.workLogUpdated) ganttStore.fetchGanttData(projectId)
        const message = (name: string) =>
          fields.commentAdded
            ? `${actor} 评论了${formatTask(name)}`
            : fields.workLogUpdated
              ? `${actor} 更新了${formatTask(name)}的工作日志`
              : `${actor} 更新了${formatTask(name)}`
        const noticeId = notificationStore.addNotification({
          type: fields.status ? 'status_change' : 'task_updated',
          title: fields.commentAdded ? '任务评论' : fields.workLogUpdated ? '工作日志更新' : '任务更新',
          message: message(title),
          projectId,
          task: target,
        })
        if (!title && target) {
          void resolveTitle(taskId, projectId).then((name) => {
            if (name) notificationStore.updateTaskMessage(noticeId, message(name))
          })
        }
        break
      }
      case 'TASK_DELETED':
        taskStore.tasks = taskStore.tasks.filter((task) => task !== knownTask)
        ganttStore.fetchGanttData(projectId)
        notificationStore.invalidateTask(taskId, projectId)
        notificationStore.addNotification({
          type: 'task_deleted',
          title: '任务删除',
          message: `${actor} 删除了${taskLabel}`,
          projectId,
        })
        break
    }
  }

  if (!watchedStores.has(authStore)) {
    watchedStores.add(authStore)
    watch(() => authStore.memberId, () => notificationStore.clearAll(), { flush: 'sync' })
    watch(
      () => {
        const project = projectStore.currentProjectId
        return [project, authStore.projectRoles[project], authStore.isAdmin] as const
      },
      ([project]) => {
        if (stompClient?.connected) subscribeProject(project)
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
