import { aiWorkspaceApi } from '@/api/aiWorkspace'
import type { ApiError } from '@/api/sessionGuard'
import { aiAssistantError } from './useAiAssistantChat'

export type DraftCommitResult =
  | { ok: true; taskIds: string[] }
  | { ok: false; kind: 'expired' | 'denied' | 'uncertain'; message: string }

export const DRAFT_RETRY_MESSAGE = '未能确认提交结果。请用同一预览重试，不要重新创建。'

/**
 * 建单提交（从原 AiWorkspaceDialog 抽出）：
 * - 404 / 409 / 410：预览过期或项目已变更，卡片失效，重新生成后再确认；
 * - 401 / 403 / 429 / 503：权限、限流或功能关闭，预览保留，可原样重试；
 * - 其余情况（网络中断、回执不合法）结果不确定，必须用同一预览核对，不得重新建单。
 */
export async function commitTaskDraft(draftId: string): Promise<DraftCommitResult> {
  try {
    const { data } = await aiWorkspaceApi.commit(draftId, new AbortController().signal)
    if (!Array.isArray(data?.taskIds) || !data.taskIds.length) throw new Error('Invalid receipt')
    return { ok: true, taskIds: data.taskIds }
  } catch (e) {
    const status = (e as ApiError | null)?.status
    if (status === 404 || status === 409 || status === 410) {
      const reason = e instanceof Error ? e.message.trim() : ''
      return { ok: false, kind: 'expired', message: reason || '任务预览已失效，请重新生成并核对。' }
    }
    if (status === 401 || status === 403 || status === 429 || status === 503) {
      return { ok: false, kind: 'denied', message: aiAssistantError(e, '登录状态已变化，请重新登录。') }
    }
    return { ok: false, kind: 'uncertain', message: DRAFT_RETRY_MESSAGE }
  }
}

/** 距预览失效还剩多少毫秒；时间无法解析时按已失效处理。 */
export function msUntilExpiry(expiresAt: string): number {
  const timestamp = Date.parse(expiresAt || '')
  return Number.isFinite(timestamp) ? timestamp - Date.now() : 0
}

export function expiryLabel(expiresAt: string): string {
  const timestamp = Date.parse(expiresAt || '')
  return Number.isFinite(timestamp)
    ? new Date(timestamp).toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
    : ''
}

export const DRAFT_PRIORITIES: Record<string, string> = {
  LOW: '低优先级',
  MEDIUM: '中优先级',
  HIGH: '高优先级',
  URGENT: '紧急',
}
