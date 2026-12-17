import { createRouter, createWebHashHistory } from 'vue-router'
import { useAuthStore } from '@/stores'
import { ElMessage } from 'element-plus'
import { registerSessionHandlers } from '@/api/sessionGuard'
import LoginView from '@/views/LoginView.vue'

const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/login', name: 'login', component: LoginView },
    { path: '/', redirect: '/gantt' },
    { path: '/gantt', name: 'gantt', component: () => import('@/views/GanttView.vue') },
    { path: '/kanban', name: 'kanban', component: () => import('@/views/KanbanView.vue') },
    { path: '/swimlane', name: 'swimlane', component: () => import('@/views/SwimLaneView.vue') },
    { path: '/member', name: 'member', component: () => import('@/views/MemberView.vue') },
    { path: '/milestone', name: 'milestone', component: () => import('@/views/MilestoneView.vue') },
    { path: '/worklog', name: 'worklog', component: () => import('@/views/WorkLogView.vue') },
    // Admin Routes
    { path: '/admin/dashboard', name: 'admin-dashboard', component: () => import('@/views/AdminDashboard.vue') },
    { path: '/admin/projects', name: 'admin-project-manage', component: () => import('@/views/AdminProjectManage.vue') },
    { path: '/admin/tasks', name: 'admin-task-manage', component: () => import('@/views/AdminTaskManage.vue') },
    { path: '/admin/members', name: 'admin-member-manage', component: () => import('@/views/AdminMemberManage.vue') },
    { path: '/admin/ai-config', name: 'admin-ai-config', component: () => import('@/views/AdminAiConfig.vue') },
  ],
})

registerSessionHandlers({
  onNavigateLogin: () => {
    if (router.currentRoute.value.path !== '/login') {
      router.replace('/login').catch(() => {
        window.location.hash = '#/login'
      })
    }
  },
  isOnLoginPage: () => {
    const path = router.currentRoute.value.path
    const hash = (window.location.hash || '').replace(/^#/, '')
    return path === '/login' || hash === '/login' || hash.startsWith('/login?') || hash === '/register'
  },
})

// 登录态与管理路由守卫：
// 1. 未登录访问任意业务路由统一重定向到 #/login；已登录访问 /login 重定向到 /gantt。
// 2. 非管理员访问 /admin/* 时重定向回甘特图并提示（与导航隐藏「系统管理」同一判断：auth.role === 'admin'）。
router.beforeEach((to) => {
  const auth = useAuthStore()
  if (!auth.isLoggedIn) {
    if (to.path === '/login') return true
    return '/login'
  }
  if (to.path === '/login') {
    return '/gantt'
  }
  if (!to.path.startsWith('/admin')) return true
  if (auth.role === 'admin') return true
  ElMessage.warning('无权限访问系统管理')
  return '/gantt'
})

export default router
