import client from './client'
import type { ApiResponse } from '@/types'

export interface AiCapabilities {
  workLogDraft: boolean
  projectRisk: boolean
  decompose: boolean
  schedule: boolean
  copilot: boolean
  taskUpdate?: boolean
  weeklyReport?: boolean
  delayImpact?: boolean
  delayCompare?: boolean
  delayMitigation?: boolean
}

export interface WorkLogDraft {
  mode: 'model' | 'rules' | 'no_data'
  todayDone: string
  tomorrowPlan: string
  blockedReason: string
  sources: { kind: string; label: string; taskId?: string }[]
}

export interface ProjectRiskItem {
  kind: 'OVERDUE' | 'BLOCKED_DEPENDENCY' | 'CAPACITY'
  level: 'HIGH' | 'MEDIUM'
  title: string
  detail: string
  taskId?: string
  memberName?: string
  affectedTaskIds?: string[]
}

export interface ProjectRiskScan {
  projectId: string
  asOf: string
  items: ProjectRiskItem[]
}

export interface SchedulePreview {
  previewId: string
  expiresAt: string
  projectId: string
  mode: 'rules' | 'model'
  items: { taskId: string; title: string; assigneeId?: string; assigneeName?: string; reason: string }[]
}

export type AiTaskUpdateField = 'progress' | 'status' | 'blockedReason'

export interface AiTaskUpdateTarget {
  taskId: string
  title: string
}

export interface AiTaskUpdateChange {
  field: AiTaskUpdateField
  before: number | string | null
  after: number | string | null
}

export interface AiTaskUpdatePreview {
  candidates: AiTaskUpdateTarget[]
  draftId?: string
  expiresAt?: string
  task?: AiTaskUpdateTarget
  changes?: AiTaskUpdateChange[]
}

export interface AiTaskUpdateReceipt {
  draftId: string
  taskId: string
  projectId: string
}

export type WeeklyReportAudience = 'team' | 'leadership'

export interface WeeklyReportInput {
  projectId: string
  weekStart?: string
  audience: WeeklyReportAudience
}

export interface WeeklyReportPreview {
  projectId: string
  projectName: string
  weekStart: string
  weekEnd: string
  previousWeekStart: string
  audience: WeeklyReportAudience
  markdown: string
  sections: {
    key: 'delivered' | 'overdue' | 'blocked' | 'nextWeek'
    title: string
    items: { taskId: string; title: string; detail: string }[]
  }[]
  warnings: string[]
  comparison: { delivered: number; previousDelivered: number }
}

export interface DelayImpactInput {
  projectId: string
  taskId: string
  delayWorkdays: number
}

export interface DelayDates {
  taskId: string
  title: string
  originalStart: string | null
  originalEnd: string
  projectedStart: string | null
  projectedEnd: string
}

export interface DelayImpactPreview {
  projectId: string
  delayWorkdays: number
  source: DelayDates
  affected: (DelayDates & { delayWorkdays: number; viaTaskIds: string[] })[]
  milestones: { taskId: string; title: string; targetDate: string; projectedDate: string; delayWorkdays: number }[]
  warnings: string[]
}

export interface DelayCompareInput {
  projectId: string
  taskId: string
  delayWorkdaysA: number
  delayWorkdaysB: number
}

export interface DelayComparePreview {
  projectId: string
  taskId: string
  scenarioA: DelayImpactPreview
  scenarioB: DelayImpactPreview
  changedTasks: { taskId: string; title: string; scenarioAEnd: string | null; scenarioBEnd: string | null; extraWorkdays: number }[]
  changedMilestones: {
    taskId: string
    title: string
    targetDate: string
    scenarioAProjectedDate: string | null
    scenarioBProjectedDate: string | null
    scenarioADelayWorkdays: number
    scenarioBDelayWorkdays: number
  }[]
  warnings: string[]
}

export interface DelayMitigationInput {
  projectId: string
  taskId: string
  delayWorkdays: number
}
export interface DelayMitigationOptions {
  projectId: string
  taskId: string
  tasks: { taskId: string; title: string; assigneeId: string | null; assigneeName: string | null; remainingHours: number | null }[]
  members: { memberId: string; name: string; weeklyCapacity: number | null }[]
  warnings: string[]
}
export interface DelayMitigationPreview {
  projectId: string
  taskId: string
  targetTaskId: string
  taskTitle: string
  originalAssigneeName: string | null
  newAssigneeName: string
  remainingHours: number | null
  baselineEnd: string | null
  mitigatedEnd: string | null
  milestones: { taskId: string; title: string; targetDate: string | null; baselineDate: string | null; mitigatedDate: string | null }[]
  loads: { memberId: string; name: string; weeklyCapacity: number | null; baselineHours: number | null; mitigatedHours: number | null }[]
  warnings: string[]
  conclusive: boolean
  windowStart?: string | null
  windowEnd?: string | null
}
export const aiApi = {
  delayMitigationOptions: (input: DelayMitigationInput, signal: AbortSignal) =>
    client.post<ApiResponse<DelayMitigationOptions>>('/ai/delay-impact/mitigation/options', input, { signal }),
  delayMitigationPreview: (input: DelayMitigationInput & { targetTaskId: string; newAssigneeId: string }, signal: AbortSignal) =>
    client.post<ApiResponse<DelayMitigationPreview>>('/ai/delay-impact/mitigation/preview', input, { signal }),
  delayComparePreview: (input: DelayCompareInput, signal: AbortSignal) =>
    client.post<ApiResponse<DelayComparePreview>>('/ai/delay-impact/compare', input, { signal }),
  delayImpactPreview: (input: DelayImpactInput, signal: AbortSignal) =>
    client.post<ApiResponse<DelayImpactPreview>>('/ai/delay-impact/preview', input, { signal }),
  weeklyReportPreview: (input: WeeklyReportInput, signal: AbortSignal) =>
    client.post<ApiResponse<WeeklyReportPreview>>('/ai/weekly-report/preview', input, { signal }),
  taskUpdatePreview: (input: { projectId: string; text: string; taskId?: string }, signal: AbortSignal) =>
    client.post<ApiResponse<AiTaskUpdatePreview>>('/ai/task-updates/preview', input, { signal }),
  taskUpdateCommit: (draftId: string) =>
    client.post<ApiResponse<AiTaskUpdateReceipt>>(`/ai/task-updates/${encodeURIComponent(draftId)}/commit`),
  schedulePreview: (projectId: string, taskIds: string[], signal: AbortSignal) =>
    client.post<ApiResponse<SchedulePreview>>(
      `/ai/projects/${encodeURIComponent(projectId)}/schedule-preview`,
      { taskIds },
      { signal },
    ),
  scheduleCommit: (projectId: string, previewId: string) =>
    client.post<ApiResponse<{ taskIds: string[] }>>(`/ai/projects/${encodeURIComponent(projectId)}/schedule-commit`, {
      previewId,
    }),
  capabilities: (signal: AbortSignal) => client.get<ApiResponse<AiCapabilities>>('/ai/capabilities', { signal }),
  workLogDraft: (input: { projectId: string; taskId?: string; logDate: string }, signal: AbortSignal) =>
    client.post<ApiResponse<WorkLogDraft>>('/ai/work-logs/draft', input, { signal }),
  projectRisk: (projectId: string, signal: AbortSignal) =>
    client.get<ApiResponse<ProjectRiskScan>>(`/ai/projects/${encodeURIComponent(projectId)}/risk-scan`, { signal }),
}

export function aiErrorText(error: unknown, fallback: string): string {
  const status = (error as { status?: number } | null)?.status
  if (status === 403) return '你没有权限在这个项目使用此功能。'
  if (status === 404 || status === 503) return '此功能未开启，或当前项目已不可用。'
  if (status === 429) return '请求太频繁，请稍后再试。'
  if (status === 422) return '数据超过本次分析范围，请缩小选择后重试。'
  if (status === 400) return '日期、项目或关联任务已不符合要求，请检查后重试。'
  return fallback
}
