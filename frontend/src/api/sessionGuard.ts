import { ElMessage } from 'element-plus'

export interface ApiError extends Error {
  status?: number
  handled?: boolean
}

export interface SessionGuardHandlers {
  onClearSession?: () => void
  onDisconnectWs?: () => void
  onNavigateLogin?: () => void
  isOnLoginPage?: () => boolean
}

const AUTH_STORAGE_KEYS = ['token', 'memberId', 'nickname', 'role', 'userId'] as const
const UNAUTHORIZED_COOLDOWN_MS = 1500
const FORBIDDEN_COOLDOWN_MS = 600

let handlers: SessionGuardHandlers = {}
let lastUnauthorizedAt = 0
let lastForbiddenAt = 0
let lastForbiddenMsg = ''

export function registerSessionHandlers(next: Partial<SessionGuardHandlers>) {
  handlers = { ...handlers, ...next }
}

export function clearAuthStorage() {
  for (const key of AUTH_STORAGE_KEYS) {
    localStorage.removeItem(key)
  }
}

export function disconnectSessionWs() {
  handlers.onDisconnectWs?.()
}

export function isLoginLocation(): boolean {
  if (handlers.isOnLoginPage) {
    return handlers.isOnLoginPage()
  }
  const hash = (window.location.hash || '').replace(/^#/, '')
  const pathname = window.location.pathname || ''
  return (
    hash === '/login' ||
    hash.startsWith('/login?') ||
    hash === '/register' ||
    hash.startsWith('/register?') ||
    pathname === '/login' ||
    pathname === '/register'
  )
}

export function resetSessionGuard() {
  lastUnauthorizedAt = 0
  lastForbiddenAt = 0
  lastForbiddenMsg = ''
}

export function createApiError(message: string, status?: number, handled = false): ApiError {
  const err = new Error(message) as ApiError
  err.status = status
  err.handled = handled
  return err
}

export function isHandledApiError(err: unknown): boolean {
  return Boolean(err && typeof err === 'object' && (err as ApiError).handled)
}

export function resolveForbiddenMessage(data?: any): string {
  const raw = typeof data === 'string' ? data : data?.message
  if (typeof raw === 'string' && raw.trim()) {
    return raw.trim()
  }
  return '无权限执行此操作'
}

export function resolveUnauthorizedMessage(data?: any): string {
  const raw = typeof data === 'string' ? data : data?.message
  if (typeof raw === 'string' && raw.trim()) {
    return raw.trim()
  }
  return '登录已过期，请重新登录'
}

/**
 * 统一处理 HTTP 401 / 业务 code === 401：
 * 1. 清理本地失效登录态与内存状态
 * 2. 立即断开 WebSocket，停止重连
 * 3. 在冷却窗口内去重提示，避免并发 401 弹多条 toast
 * 4. 跳转回 #/login（若已在登录/注册页则不重复跳转和重复提示）
 */
export function handleUnauthorized(message?: string, now = Date.now()): boolean {
  const alreadyOnLogin = isLoginLocation()
  clearAuthStorage()
  handlers.onClearSession?.()
  handlers.onDisconnectWs?.()

  if (alreadyOnLogin) {
    return false
  }

  if (lastUnauthorizedAt && now - lastUnauthorizedAt < UNAUTHORIZED_COOLDOWN_MS) {
    return false
  }
  lastUnauthorizedAt = now

  ElMessage.warning(resolveUnauthorizedMessage(message))

  if (handlers.onNavigateLogin) {
    handlers.onNavigateLogin()
  } else if (window.location.hash !== '#/login') {
    window.location.hash = '#/login'
  }

  return true
}

/**
 * 统一处理 HTTP 403 / 业务 code === 403 兜底提示（并对短时间并发 403 去重）
 */
export function handleForbidden(data?: any, now = Date.now()): string {
  const msg = resolveForbiddenMessage(data)
  if (!(lastForbiddenAt && now - lastForbiddenAt < FORBIDDEN_COOLDOWN_MS && lastForbiddenMsg === msg)) {
    lastForbiddenAt = now
    lastForbiddenMsg = msg
    ElMessage.error(msg)
  }
  return msg
}
