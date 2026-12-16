import { createRouter, createWebHashHistory } from 'vue-router'
import { useAuthStore } from '@/stores'
import { ElMessage } from 'element-plus'

const router = createRouter({
  history: createWebHashHistory(),
  routes: [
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
  ],
})

// 非管理员访问 /admin/* 时重定向回甘特图并提示（与导航隐藏「系统管理」同一判断：auth.role === 'admin'）。
// 挡住直接输入地址、刷新页面和命令面板跳转三条路径；仅前端缓解，不改变接口行为。
router.beforeEach((to) => {
  if (!to.path.startsWith('/admin')) return true
  const auth = useAuthStore()
  if (auth.role === 'admin') return true
  ElMessage.warning('无权限访问系统管理')
  return '/gantt'
})

export default router
