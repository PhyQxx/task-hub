import client from './client'
import type { ApiResponse } from '@/types'

export type AiScene = 'decompose' | 'schedule' | 'copilot'
export type AiProviderId = 'deepseek' | 'glm'
export type AiThinkingMode = 'disabled' | 'enabled' | 'providerDefault'
export interface AiProviderOption {
  id: AiProviderId
  label: string
  models: string[]
  defaultEndpoint: string
  credentialConfigured: boolean
}
export interface AiAdminWrite {
  provider: AiProviderId
  apiEndpoint: string
  thinkingMode: AiThinkingMode
  version: number
  modelName: string
  enabled: boolean
  scenes: AiScene[]
  projects: string[]
  apiKey?: string
  clearApiKey?: boolean
}
export interface AiAdminConfig extends AiAdminWrite {
  providers: AiProviderOption[]
  keyStorageAvailable: boolean
  endpointAllowed: boolean
  credentialStored: boolean
  environmentEnabled: boolean
  credentialConfigured: boolean
  allowedProjects: string[]
  available: boolean
}
export interface AiAdminMetrics {
  attempted: number
  succeeded: number
  failed: number
  rejected: number
}
export const aiAdminApi = {
  config: (signal: AbortSignal) => client.get<ApiResponse<AiAdminConfig>>('/admin/ai/config', { signal }),
  testConnection: () => client.post<ApiResponse<{ ok: boolean; elapsedMs: number }>>('/admin/ai/test-connection', {}),
  metrics: (signal: AbortSignal) => client.get<ApiResponse<AiAdminMetrics>>('/admin/ai/metrics', { signal }),
  save: (body: AiAdminWrite) => client.put<ApiResponse<AiAdminConfig>>('/admin/ai/config', body),
}
