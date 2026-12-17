import { aiWorkspaceApi, type CopilotAnswer } from '@/api/aiWorkspace'
import { aiErrorText } from '@/api/ai'
import type { ApiError } from '@/api/sessionGuard'

export type AiIntent = 'qa' | 'risk' | 'estimate' | 'worklog' | 'schedule' | 'draft'

/**
 * 保守的关键词判断，只决定一条消息按哪种能力处理。
 * 判错不会产生写入：建单只出预览，用户也可以在发送前改模式。
 */
export function detectIntent(text: string): AiIntent {
  const t = text.trim()
  const lines = t.split(/[\n；;]/)
    .map((x) => x.trim())
    .filter(Boolean)
  if (/(建单|拆成任务|拆解|拆成\d*条|创建任务|新建任务|把下面.*拆)/.test(t)) return 'draft'
  if (lines.length >= 2 && lines.every((x) => /^(?:[-*•]|\d{1,2}[.、)])\s*\S/.test(x))) return 'draft'
  if (/风险/.test(t)) return 'risk'
  if (/(工时|估算|多久|耗时)/.test(t)) return 'estimate'
  if (/(日志|日报|今天做了)/.test(t)) return 'worklog'
  if (/(排程|负责人|分配给|派给)/.test(t)) return 'schedule'
  return 'qa'
}

/** 400 保留服务端给出的校验说明（如「问题不能为空或超过 500 字」），其余状态码用统一文案。 */
export function aiAssistantError(error: unknown, fallback: string): string {
  const status = (error as ApiError | null)?.status
  if (status === 400 && error instanceof Error && error.message.trim()) return error.message.trim()
  return aiErrorText(error, fallback)
}

export interface CopilotAskInput {
  projectId: string
  question: string
  sessionId?: string
  signal: AbortSignal
  onStatus?: (text: string) => void
  onText?: (line: string) => void
}

/**
 * 项目问答：优先走 SSE 流式接口，旧版后端自动回退到普通接口。
 * 服务端会话 30 分钟过期、重启后丢失时返回 404，此时不带会话再问一次，等同开新会话。
 */
export async function askCopilot(input: CopilotAskInput): Promise<{ answer: CopilotAnswer; recovered: boolean }> {
  const ask = (sessionId: string | undefined) =>
    aiWorkspaceApi.askStream(
      input.projectId,
      input.question,
      sessionId,
      input.signal,
      input.onStatus || (() => {}),
      input.onText || (() => {}),
    )
  try {
    const { data } = await ask(input.sessionId)
    return { answer: data, recovered: false }
  } catch (e) {
    if (!input.sessionId || input.signal.aborted || (e as ApiError | null)?.status !== 404) throw e
    const { data } = await ask(undefined)
    return { answer: data, recovered: true }
  }
}

export function isCopilotAnswer(data: unknown): data is CopilotAnswer {
  return (
    !!data &&
    typeof (data as CopilotAnswer).answer === 'string' &&
    Array.isArray((data as CopilotAnswer).sources)
  )
}
