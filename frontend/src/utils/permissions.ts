/**
 * 前端权限判断辅助函数（与后端 SecurityConfig / Controller §4 权限规则表严格对齐）
 */

export interface ProjectLike {
  projectId: string
}

/** 是否全局管理员（对应后端 ROLE_ADMIN） */
export function isGlobalAdmin(globalRole?: string | null): boolean {
  return globalRole === 'admin'
}

/** 判断角色是否具备项目编辑权限（全局 admin 或项目 owner/member） */
export function canEditProjectRole(globalRole?: string | null, projectRole?: string | null): boolean {
  if (isGlobalAdmin(globalRole)) return true
  return projectRole === 'owner' || projectRole === 'member'
}

/** 判断当前用户是否可编辑指定项目（用于任务创建/编辑/拖拽/跨项目移动） */
export function canEditProject(
  globalRole: string | null | undefined,
  projectId: string | null | undefined,
  projectRoles: Record<string, string> = {},
  currentProjectId?: string,
  currentProjectRole?: string,
): boolean {
  if (isGlobalAdmin(globalRole)) return true
  if (!projectId) return false
  const mappedRole = projectRoles[projectId]
  const resolvedRole =
    mappedRole !== undefined ? mappedRole : projectId === currentProjectId ? currentProjectRole : undefined
  return canEditProjectRole(globalRole, resolvedRole)
}

/** 过滤出当前用户拥有 canEdit 权限的项目列表（用于新建任务下拉与跨项目移动下拉） */
export function getEditableProjects<T extends ProjectLike>(
  projects: T[],
  globalRole: string | null | undefined,
  projectRoles: Record<string, string> = {},
  currentProjectId?: string,
  currentProjectRole?: string,
): T[] {
  if (isGlobalAdmin(globalRole)) return projects
  return projects.filter((p) =>
    canEditProject(globalRole, p.projectId, projectRoles, currentProjectId, currentProjectRole),
  )
}

/**
 * 判断当前视图范围内是否允许新建任务（解决 S-1）：
 * - 单项目视图：必须对该项目具备 canEdit（admin / owner / member）
 * - 所有项目概览（currentProjectId === ''）：至少存在一个具备 canEdit 的项目
 */
export function canCreateTaskInScope(
  globalRole: string | null | undefined,
  currentProjectId: string,
  projects: ProjectLike[],
  projectRoles: Record<string, string> = {},
  currentProjectRole?: string,
): boolean {
  if (currentProjectId) {
    return canEditProject(globalRole, currentProjectId, projectRoles, currentProjectId, currentProjectRole)
  }
  return getEditableProjects(projects, globalRole, projectRoles, currentProjectId, currentProjectRole).length > 0
}

/** 仅全局 admin 可用的写操作（后端 hasRole("ADMIN")） */
export function canDeleteTask(globalRole?: string | null): boolean {
  return isGlobalAdmin(globalRole)
}

export function canManageMilestone(globalRole?: string | null): boolean {
  return isGlobalAdmin(globalRole)
}

export function canSmartSchedule(globalRole?: string | null): boolean {
  return isGlobalAdmin(globalRole)
}

export function canManageGanttLinks(globalRole?: string | null): boolean {
  return isGlobalAdmin(globalRole)
}

export function canReorderTasks(globalRole?: string | null): boolean {
  return isGlobalAdmin(globalRole)
}

export function canManageProjects(globalRole?: string | null): boolean {
  return isGlobalAdmin(globalRole)
}

export function canManageMembers(globalRole?: string | null): boolean {
  return isGlobalAdmin(globalRole)
}
