import axios from 'axios'
import type { AxiosInstance, InternalAxiosRequestConfig, AxiosResponse, AxiosRequestConfig } from 'axios'
import { createApiError, handleForbidden, handleUnauthorized, resolveUnauthorizedMessage } from './sessionGuard'

const baseURL = (import.meta as any).env?.VITE_API_BASE_URL || '/api'

export const rawClient: AxiosInstance = axios.create({
  baseURL,
  timeout: 15000,
  headers: { 'Content-Type': 'application/json' },
})

// 请求拦截器：附加 JWT token 和用户ID
rawClient.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const token = localStorage.getItem('token')
  if (token) {
    config.headers.set('Authorization', `Bearer ${token}`)
  }
  const memberId = localStorage.getItem('memberId')
  if (memberId) {
    config.headers.set('X-User-Id', memberId)
  }
  return config
})

export function handleResponseSuccess(res: AxiosResponse) {
  const code = res.data?.code
  if (code === 401) {
    const msg = resolveUnauthorizedMessage(res.data)
    handleUnauthorized(msg)
    return Promise.reject(createApiError(msg, 401, true))
  }
  if (code === 403) {
    const msg = handleForbidden(res.data)
    return Promise.reject(createApiError(msg, 403, true))
  }
  // 服务端也会用 HTTP 200 返回权限或校验错误，保留表单供重试
  if (code && !res.config.url?.startsWith('/auth/')) {
    return Promise.reject(createApiError(res.data.message || '操作失败', code, false))
  }
  return res.data as any
}

export function handleResponseError(err: any) {
  const status = err?.response?.status
  const data = err?.response?.data
  if (status === 401 || data?.code === 401) {
    const msg = resolveUnauthorizedMessage(data)
    handleUnauthorized(msg)
    return Promise.reject(createApiError(msg, 401, true))
  }
  if (status === 403 || data?.code === 403) {
    const msg = handleForbidden(data)
    return Promise.reject(createApiError(msg, 403, true))
  }
  const msg = data?.message || err?.message || '网络错误'
  return Promise.reject(createApiError(msg, status, false))
}

// 响应拦截器：解包 ApiResponse 并统一处理 401/403
rawClient.interceptors.response.use(handleResponseSuccess, handleResponseError)

// 包装后的客户端，返回类型为 ApiResponse<T>（拦截器已解包）
const client = {
  get: <T>(url: string, config?: AxiosRequestConfig) => rawClient.get(url, config).then((res) => res as unknown as T),
  post: <T>(url: string, data?: any, config?: AxiosRequestConfig) =>
    rawClient.post(url, data, config).then((res) => res as unknown as T),
  put: <T>(url: string, data?: any, config?: AxiosRequestConfig) =>
    rawClient.put(url, data, config).then((res) => res as unknown as T),
  delete: <T>(url: string, config?: AxiosRequestConfig) =>
    rawClient.delete(url, config).then((res) => res as unknown as T),
}

export default client
