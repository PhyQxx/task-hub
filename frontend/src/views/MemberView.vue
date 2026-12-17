<template>
  <div class="member-view">
    <Teleport to="#tools">
      <el-input v-model="keyword" placeholder="搜索成员..." clearable size="small" class="search-input">
        <template #prefix>
          <HubIcon name="search" />
        </template>
      </el-input>
    </Teleport>
    <div v-if="loadError" class="alert" role="alert">
      成员加载失败 <el-button @click="loadMembers" link type="primary">
        重试
      </el-button>
    </div>

    <div v-if="memberStore?.roles?.length" class="role-guide">
      <div v-for="role in memberStore?.roles || []" :key="role" class="role-guide-item">
        <span class="role-badge" :class="'role-' + roleKey(role)">{{ roleLabel(role) }}</span>
      </div>
    </div>

    <div v-if="loading" class="loading-wrap">
      <div class="spinner" />
    </div>

    <div v-else class="member-grid">
      <div v-for="member in filteredMembers" :key="member.memberId" class="member-card">
        <div class="card-header">
          <el-avatar :size="40" class="member-avatar" :style="{ background: getAvatarColor(member.nickname) }">
            {{ member.nickname?.slice(0, 1) }}
          </el-avatar>
          <div class="member-basic">
            <div class="name-row">
              <span class="member-name">{{ member.nickname }}</span>
              <span class="capacity-tag">{{ member.weeklyCapacity || 40 }}h/周</span>
            </div>
            <div class="role-row">
              <span :class="['role-badge', 'role-' + (member.role || 'member').toLowerCase()]">
                {{ roleLabel((member.role || 'member').toUpperCase()) }}
              </span>
              <span v-if="member.phone" class="member-phone">{{ member.phone }}</span>
            </div>
          </div>
        </div>

        <div class="workload-panel">
          <div class="panel-header">
            <span class="panel-title">本周负载</span>
            <span :class="['load-status', 'load-' + getWeekLoadLevel(member.loadData)]">
              {{ getLoadLabel(member.loadData) }}
            </span>
          </div>
          <div class="load-bar">
            <div
              class="load-fill"
              :style="{
                width: Math.min(100, getWeekLoad(member.loadData)) + '%',
                background: getLoadColor(member.loadData),
              }"
            />
          </div>
          <div class="load-meta">
            <span>{{ getWeekTasks(member.loadData) }} 个任务</span>
            <span class="percent-val">{{ getWeekLoad(member.loadData) }}%</span>
          </div>
        </div>

        <div v-if="member.loadData?.weeks?.length" class="trend-panel">
          <div class="panel-title">
            近4周趋势
          </div>
          <div class="trend-chart">
            <div v-for="week in member.loadData.weeks.slice(0, 4)" :key="week.week" class="trend-col">
              <div class="trend-bar-wrap">
                <div
                  class="trend-bar"
                  :style="{
                    height: Math.min(100, week.loadPercent) + '%',
                    background: getLoadColor({ loadPercent: week.loadPercent }),
                  }"
                />
              </div>
              <span class="week-label">{{ week.week.slice(-2) }}w</span>
            </div>
          </div>
        </div>

        <div class="task-panel">
          <div class="panel-header">
            <span class="panel-title">任务列表</span>
            <span class="task-count">{{ member.tasks?.length || 0 }}</span>
          </div>

          <div v-if="member.tasksLoading" class="panel-msg">
            加载中...
          </div>
          <div v-else-if="!member.tasks?.length" class="panel-msg">
            暂无活跃任务
          </div>
          <div v-else class="task-mini-list">
            <button
              v-for="task in member.expanded ? member.tasks : member.tasks.slice(0, 5)"
              :key="task.id"
              :data-task="String(task.taskId || task.id)"
              :aria-pressed="selected === String(task.taskId || task.id)"
              :title="task.title"
              class="task-mini-item"
              @click="openDetail(String(task.taskId || task.id))"
            >
              <span class="status-dot" :class="'status-' + (task.status || '').toLowerCase()" />
              <span class="task-title">{{ task.title }}</span>
              <span :class="['priority-dot', 'p-' + (task.priority || 'MEDIUM').toLowerCase()]" />
            </button>
            <button v-if="member.tasks.length > 5" class="more-tasks" @click="member.expanded = !member.expanded">
              {{ member.expanded ? '收起' : '查看全部任务' }}
            </button>
          </div>
        </div>
      </div>
    </div>

    <div v-if="!loadError && !loading && filteredMembers.length === 0" class="empty-state">
      <span class="empty-icon"><HubIcon name="member" :size="32" /></span>
      <p>{{ keyword ? '未找到匹配成员' : '暂无团队成员数据' }}</p>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted, onBeforeUnmount, computed } from 'vue'
import { memberApi } from '@/api'
import { openDetail, selected } from '@/composables/useTaskSelection'
import { useMemberStore } from '@/stores'

const memberStore = useMemberStore()
const members = ref<any[]>([])
const loadError = ref(false)
const loading = ref(false)
const keyword = ref('')

const filteredMembers = computed(() => {
  if (!keyword.value.trim()) return members.value
  const kw = keyword.value.trim().toLowerCase()
  return members.value.filter(
    (m) => (m.nickname || '').toLowerCase().includes(kw) || (m.phone || '').toLowerCase().includes(kw),
  )
})

interface LoadData {
  weeks?: { week: string; loadPercent: number; taskCount: number; loadLevel: string }[]
  loadPercent?: number
  taskCount?: number
  loadLevel?: string
}

function getWeekLoad(loadData?: LoadData): number {
  if (!loadData) return 0
  if (loadData.weeks?.length) return loadData.weeks[0].loadPercent
  return loadData.loadPercent || 0
}

function getWeekTasks(loadData?: LoadData): number {
  if (!loadData) return 0
  if (loadData.weeks?.length) return loadData.weeks[0].taskCount
  return loadData.taskCount || 0
}

function getWeekLoadLevel(loadData?: LoadData): string {
  if (!loadData) return 'normal'
  if (loadData.weeks?.length) return loadData.weeks[0].loadLevel || 'normal'
  return loadData.loadLevel || 'normal'
}

function getLoadLabel(loadData?: LoadData): string {
  const level = getWeekLoadLevel(loadData)
  const map: Record<string, string> = { idle: '空闲', normal: '正常', busy: '繁忙', overloaded: '过载' }
  return map[level] || '正常'
}

function getLoadColor(loadData?: LoadData): string {
  const level = getWeekLoadLevel(loadData)
  const map: Record<string, string> = {
    idle: 'var(--text-faint)',
    normal: 'var(--success)',
    busy: 'var(--warning)',
    overloaded: 'var(--danger)',
  }
  return map[level] || 'var(--success)'
}

function getAvatarColor(name?: string): string {
  if (!name) return '#64b5f6'
  const colors = ['#5B8DEF', '#32d583', '#f5a623', '#ec5f5f', '#8b5cf6', '#ec4899']
  let hash = 0
  for (const c of name) hash = (hash * 31 + c.charCodeAt(0)) & 0xffffffff
  return colors[Math.abs(hash) % colors.length]
}

async function loadMembers() {
  loadError.value = false
  loading.value = !members.value.length
  try {
    const res = await memberApi.list()
    members.value = (res.data || []).map((m: any) => ({ ...m }))
    await Promise.all(
      members.value.map(async (m) => {
        m.tasksLoading = true
        try {
          const [trendRes, tasksRes] = await Promise.all([
            memberApi.loadTrend(m.memberId),
            memberApi.memberTasks(m.memberId),
          ])
          m.loadData = trendRes.data || {}
          m.tasks = tasksRes.data || []
        } catch {
          loadError.value = true
        m.loadData = {}
          m.tasks = []
        } finally {
          m.tasksLoading = false
        }
      }),
    )
  } catch (err) {
    loadError.value = true
  } finally {
    loading.value = false
  }
}

// 后端可能返回小写角色码（admin/user）或大写（ADMIN/USER），统一转大写后映射。
function roleKey(role: string): string {
  const map: Record<string, string> = {
    ADMIN: 'admin',
    PM: 'pd',
    DEV: 'dev',
    DES: 'des',
    QA: 'qa',
    OPS: 'ops',
  }
  return map[role.toUpperCase()] || 'member'
}

function roleLabel(role: string): string {
  const map: Record<string, string> = {
    ADMIN: '管理员',
    PM: 'PM',
    DEV: '开发',
    DES: '设计',
    QA: '测试',
    OPS: '运维',
    USER: '成员',
    MEMBER: '成员',
    VIEWER: '访客',
  }
  return map[role.toUpperCase()] || role
}

onBeforeUnmount(() => window.removeEventListener('task-updated', loadMembers))
onMounted(() => {
  window.addEventListener('task-updated', loadMembers)
  memberStore.fetchRoles().catch(() => {})
  loadMembers()
})
</script>
