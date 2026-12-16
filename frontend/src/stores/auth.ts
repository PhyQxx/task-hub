import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import client from '@/api/client'
import type { ApiResponse } from '@/types'
import {
  clearAuthStorage,
  disconnectSessionWs,
  handleUnauthorized,
  registerSessionHandlers,
  resetSessionGuard,
} from '@/api/sessionGuard'
import { canEditProject as checkCanEditProject, isGlobalAdmin } from '@/utils/permissions'

interface LoginData {
  token: string
  memberId: string
  nickname: string
  role: string
}

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string>(localStorage.getItem('token') || '')
  const memberId = ref<string>(localStorage.getItem('memberId') || '')
  const nickname = ref<string>(localStorage.getItem('nickname') || '')
  const role = ref<string>(localStorage.getItem('role') || '')
  const projectRole = ref<string>('') // 当前项目中的角色：owner/member/viewer/none
  const projectRoles = ref<Record<string, string>>({}) // 全项目角色缓存：{ [projectId]: role }

  const isLoggedIn = computed(() => !!token.value)
  const isAdmin = computed(() => isGlobalAdmin(role.value))
  const isProjectOwner = computed(() => role.value === 'admin' || projectRole.value === 'owner')
  const canEditProject = computed(
    () => role.value === 'admin' || projectRole.value === 'owner' || projectRole.value === 'member',
  )

  function clearSession() {
    token.value = ''
    memberId.value = ''
    nickname.value = ''
    role.value = ''
    projectRole.value = ''
    projectRoles.value = {}
    clearAuthStorage()
    disconnectSessionWs()
  }

  registerSessionHandlers({
    onClearSession: clearSession,
  })

  function setUser(data: LoginData) {
    resetSessionGuard()
    token.value = data.token
    memberId.value = data.memberId
    nickname.value = data.nickname
    role.value = data.role
    projectRole.value = ''
    projectRoles.value = {}
    localStorage.setItem('token', data.token)
    localStorage.setItem('memberId', data.memberId)
    localStorage.setItem('nickname', data.nickname)
    localStorage.setItem('role', data.role)
  }

  function setProjectRole(r: string, projectId?: string) {
    projectRole.value = r
    if (projectId) {
      projectRoles.value = { ...projectRoles.value, [projectId]: r }
    }
  }

  function setProjectRoles(rolesMap: Record<string, string>) {
    projectRoles.value = { ...rolesMap }
  }

  function canEditProjectById(projectId?: string | null, currentProjectId?: string): boolean {
    return checkCanEditProject(role.value, projectId, projectRoles.value, currentProjectId, projectRole.value)
  }

  function logout() {
    client.post('/auth/logout').catch(() => {})
    clearSession()
    if (window.location.hash !== '#/login') {
      window.location.hash = '#/login'
    }
  }

  async function fetchMe(): Promise<boolean> {
    if (!token.value) return false
    try {
      const res = await client.get<ApiResponse<any>>('/auth/me')
      if (res.code === 0 && res.data) {
        if (res.data.memberId) {
          memberId.value = res.data.memberId
          localStorage.setItem('memberId', memberId.value)
        }
        nickname.value = res.data.nickname || nickname.value
        role.value = res.data.role || role.value
        localStorage.setItem('nickname', nickname.value)
        localStorage.setItem('role', role.value)
        return true
      }
      // /api/auth/me 白名单在 token 失效/停用/删除时返回 HTTP 200 + code: 1 "未登录"
      if (res.code && res.code !== 0) {
        handleUnauthorized('登录已过期，请重新登录')
        return false
      }
      return true
    } catch {
      return false
    }
  }

  return {
    token,
    memberId,
    nickname,
    role,
    projectRole,
    projectRoles,
    isLoggedIn,
    isAdmin,
    isProjectOwner,
    canEditProject,
    setUser,
    setProjectRole,
    setProjectRoles,
    canEditProjectById,
    clearSession,
    logout,
    fetchMe,
  }
})
