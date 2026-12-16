// ===== API 类型定义 =====

// 通用响应
export interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

// 项目
export interface Project {
  id: string
  projectId: string
  name: string
  description?: string
  status: 'ACTIVE' | 'ARCHIVED'
  createdAt: string
  updatedAt: string
}

// 成员（与后端 Member 实体字段对齐）
export interface Member {
  id: number
  memberId: string
  nickname: string
  phone?: string
  avatar?: string
  role: string
  email?: string
  createdAt: string
}

// 任务
export interface Task {
  id: string | number
  taskId?: string // 业务ID，如 TT-20260410-001
  projectId: string
  title: string
  description?: string
  status: 'TODO' | 'IN_PROGRESS' | 'BLOCKED' | 'DONE'
  priority: 'LOW' | 'MEDIUM' | 'HIGH' | 'URGENT'
  assignee_id?: string
  assigneeId?: string
  assigneeName?: string
  milestoneId?: string
  startDate?: string
  endDate?: string
  progress: number // 0-100
  parentId?: string
  type?: 'TASK' | 'MILESTONE'
  createdAt: string
  updatedAt: string
}

// 任务依赖
export interface TaskDependency {
  id: string
  taskId: string
  dependsOn: string
  dependencyType: 'FS' | 'SS' | 'FF' | 'SF' // finish-start, start-start, finish-finish, start-finish
}

// 里程碑
export interface Milestone {
  id: string
  projectId: string
  name: string
  date: string
  completed: boolean
  createdAt: string
}

// 工作日志（与后端 TaskWorkLog 实体字段对齐）
export interface WorkLog {
  id: string
  logDate?: string
  logId: string
  taskId?: string
  userId: string
  date: string // 对应 logDate，yyyy-MM-dd
  todayDone: string // 后端字段：今日完成
  tomorrowPlan: string
  blockedReason?: string // 后端字段：阻碍原因
  hoursSpent?: number // 后端字段：花费工时
  currentStatus?: string // 后端字段：当前状态
  createdAt: string
  updatedAt: string
}

// ===== dhtmlxGantt 数据格式 =====
export interface GanttTask {
  id: string | number
  text: string
  start_date: Date
  end_date: Date
  duration: number // 天数
  progress: number // 0-1
  parent?: string | number
  type?: string
  status?: string
  assigneeName?: string
  description?: string
  priority?: string
  open?: boolean
}

export interface GanttLink {
  id: string | number
  source: string | number
  target: string | number
  type: string // '0'=finish-start
}

export interface GanttDataVO {
  tasks: GanttTask[]
  links: GanttLink[]
  milestones: Milestone[]
}

// ===== 看板 =====
export interface KanbanColumn {
  key: Task['status']
  label: string
  color: string
  tasks: Task[]
}

// ===== 泳道视图 =====
export interface SwimLane {
  memberId: string
  memberName: string
  memberAvatar?: string
  tasks: Task[]
}
