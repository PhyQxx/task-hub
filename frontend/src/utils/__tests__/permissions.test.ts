import { describe, expect, it } from 'vitest'
import {
  canCreateTaskInScope,
  canDeleteTask,
  canEditProject,
  canEditProjectRole,
  canManageGanttLinks,
  canManageMembers,
  canManageMilestone,
  canManageProjects,
  canReorderTasks,
  canSmartSchedule,
  getEditableProjects,
  isGlobalAdmin,
} from '@/utils/permissions'

const sampleProjects = [
  { projectId: 'PRJ-1', name: '项目一' },
  { projectId: 'PRJ-2', name: '项目二' },
  { projectId: 'PRJ-3', name: '项目三' },
]

describe('permissions 权限规则辅助函数（与后端 §4 规则表对齐）', () => {
  it('正确区分全局 admin 与普通用户', () => {
    expect(isGlobalAdmin('admin')).toBe(true)
    expect(isGlobalAdmin('user')).toBe(false)
    expect(isGlobalAdmin('owner')).toBe(false)
    expect(isGlobalAdmin('')).toBe(false)
    expect(isGlobalAdmin(null)).toBe(false)
  })

  it('仅全局 admin 可执行删除任务、里程碑管理、智能排程、依赖连线、重排与项目/成员管理（B-2 / QA-DEF-1）', () => {
    for (const check of [
      canDeleteTask,
      canManageMilestone,
      canSmartSchedule,
      canManageGanttLinks,
      canReorderTasks,
      canManageProjects,
      canManageMembers,
    ]) {
      expect(check('admin')).toBe(true)
      expect(check('user')).toBe(false)
      expect(check('owner')).toBe(false)
      expect(check('member')).toBe(false)
      expect(check('viewer')).toBe(false)
      expect(check('')).toBe(false)
    }
  })

  it('canEditProjectRole 允许 admin 与项目 owner/member，拒绝 viewer/none', () => {
    expect(canEditProjectRole('admin', 'none')).toBe(true)
    expect(canEditProjectRole('user', 'owner')).toBe(true)
    expect(canEditProjectRole('user', 'member')).toBe(true)
    expect(canEditProjectRole('user', 'viewer')).toBe(false)
    expect(canEditProjectRole('user', 'none')).toBe(false)
    expect(canEditProjectRole('user', '')).toBe(false)
  })

  it('getEditableProjects 仅保留当前用户可编辑的目标项目（防止 QA-DEF-3 跨项目移动 403）', () => {
    const roles = { 'PRJ-1': 'owner', 'PRJ-2': 'viewer', 'PRJ-3': 'member' }
    expect(getEditableProjects(sampleProjects, 'admin', {})).toHaveLength(3)
    expect(getEditableProjects(sampleProjects, 'user', roles).map((p) => p.projectId)).toEqual(['PRJ-1', 'PRJ-3'])
    expect(getEditableProjects(sampleProjects, 'user', { 'PRJ-1': 'viewer', 'PRJ-2': 'none' })).toEqual([])
  })

  it('canEditProject 按项目角色缓存精确判定', () => {
    const roles = { 'PRJ-1': 'member', 'PRJ-2': 'viewer', 'PRJ-3': 'none' }
    expect(canEditProject('user', 'PRJ-1', roles)).toBe(true)
    expect(canEditProject('user', 'PRJ-2', roles)).toBe(false)
    expect(canEditProject('user', 'PRJ-3', roles)).toBe(false)
    expect(canEditProject('user', '', roles)).toBe(false)
    expect(canEditProject('admin', 'PRJ-3', roles)).toBe(true)
  })

  it('canCreateTaskInScope 解决单项目与所有项目概览新建任务入口控制（S-1）', () => {
    const mixedRoles = { 'PRJ-1': 'member', 'PRJ-2': 'viewer', 'PRJ-3': 'none' }
    const readonlyRoles = { 'PRJ-1': 'viewer', 'PRJ-2': 'none', 'PRJ-3': 'none' }

    // 单项目视图
    expect(canCreateTaskInScope('user', 'PRJ-1', sampleProjects, mixedRoles)).toBe(true)
    expect(canCreateTaskInScope('user', 'PRJ-2', sampleProjects, mixedRoles)).toBe(false)
    expect(canCreateTaskInScope('user', 'PRJ-3', sampleProjects, mixedRoles)).toBe(false)
    expect(canCreateTaskInScope('admin', 'PRJ-3', sampleProjects, readonlyRoles)).toBe(true)

    // 所有项目概览（currentProjectId === ''）
    expect(canCreateTaskInScope('admin', '', sampleProjects, {})).toBe(true)
    expect(canCreateTaskInScope('user', '', sampleProjects, mixedRoles)).toBe(true)
    expect(canCreateTaskInScope('user', '', sampleProjects, readonlyRoles)).toBe(false)
    expect(canCreateTaskInScope('user', '', [], {})).toBe(false)
  })
})
