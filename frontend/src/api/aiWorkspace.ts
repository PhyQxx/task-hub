import client from './client'
import type { ApiResponse } from '@/types'
import { createApiError, handleForbidden, handleUnauthorized } from './sessionGuard'

export interface DraftTask {
  tempId: string
  title: string
  description?: string
  estimatedHours?: number
  priority?: string
  assigneeId?: string
  startDate?: string
  endDate?: string
  dependsOnTempIds?: string[]
}

export interface TaskDraft {
  draftId: string
  expiresAt: string
  mode: 'model' | 'rules'
  tasks: DraftTask[]
}

export interface TaskSource {
  taskId: string
  label: string
}

export interface CopilotAnswer {
  sessionId: string
  answer: string
  mode: 'model' | 'rules'
  sources: TaskSource[]
}

export interface TaskEstimate {
  samples: number
  medianHours?: number
  lowHours?: number
  highHours?: number
  sources: TaskSource[]
}

const projectPath = (id: string) => '/ai/projects/' + encodeURIComponent(id)

async function askStream(
  projectId: string, question: string, sessionId: string | undefined, signal: AbortSignal,
  onStatus: (text: string) => void, onText: (text: string) => void,
): Promise<ApiResponse<CopilotAnswer>> {
  const path = projectPath(projectId) + '/copilot'
  const token = localStorage.getItem('token')
  if (!token) throw createApiError('请先登录', 401)
  const base = (import.meta.env.VITE_API_BASE_URL || '/api').replace(/\/+$/, '')
  const res = await fetch(base + path + '/stream', {
    method: 'POST',
    headers: { Authorization: 'Bearer ' + token, Accept: 'text/event-stream', 'Content-Type': 'application/json' },
    body: JSON.stringify({ question, sessionId }),
    signal,
  })
  if ([404, 405, 406].includes(res.status)) {
    await res.body?.cancel()
    return client.post<ApiResponse<CopilotAnswer>>(path, { question, sessionId }, { signal })
  }
  function fail(status: number) {
    if (status === 401) handleUnauthorized()
    if (status === 403) handleForbidden()
    return createApiError('项目助手暂不可用', status, status === 401 || status === 403)
  }
  if (!res.ok || !res.body || !res.headers.get('content-type')?.includes('text/event-stream')) {
    await res.body?.cancel()
    throw fail(res.status)
  }
  const reader = res.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  let received = 0
  try {
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      received += value.byteLength
      if (received > 65536) throw new Error('Stream exceeded its size limit')
      buffer += decoder.decode(value, { stream: true }).replace(/\r/g, '')
      let index: number
      while ((index = buffer.indexOf('\n\n')) >= 0) {
        const rows = buffer.slice(0, index).split('\n')
        buffer = buffer.slice(index + 2)
        const event = rows.find((r) => r.startsWith('event:'))?.slice(6).trim()
        const data = rows.filter((r) => r.startsWith('data:')).map((r) => r.slice(5).trimStart()).join('\n')
        if (!data) continue
        const payload = JSON.parse(data)
        if (event === 'status') onStatus('正在读取当前项目的可见任务…')
        if (event === 'text' && typeof payload.text === 'string') onText(payload.text)
        if (event === 'failure' || (event === 'result' && payload.code !== 0)) throw fail(payload.code || 503)
        if (event === 'result') return payload as ApiResponse<CopilotAnswer>
      }
    }
    throw new Error('项目助手连接中断')
  } finally {
    await reader.cancel().catch(() => {})
    reader.releaseLock()
  }
}

export const aiWorkspaceApi = {
  askStream,
  decompose: (projectId: string, prompt: string, signal: AbortSignal) =>
    client.post<ApiResponse<TaskDraft>>('/ai/tasks/decompose', { projectId, prompt }, { signal }),
  commit: (draftId: string, signal: AbortSignal) =>
    client.post<ApiResponse<{ taskIds: string[] }>>('/ai/drafts/' + encodeURIComponent(draftId) + '/commit', {}, { signal }),
  ask: (projectId: string, question: string, sessionId: string | undefined, signal: AbortSignal) =>
    client.post<ApiResponse<CopilotAnswer>>(projectPath(projectId) + '/copilot', { question, sessionId }, { signal }),
  deleteSession: (projectId: string, sessionId: string, signal: AbortSignal) =>
    client.delete<ApiResponse<boolean>>(projectPath(projectId) + '/copilot/sessions/' + encodeURIComponent(sessionId), { signal }),
  estimate: (projectId: string, taskId: string, signal: AbortSignal) =>
    client.get<ApiResponse<TaskEstimate>>(projectPath(projectId) + '/estimate', { signal, params: { taskId } }),
}
