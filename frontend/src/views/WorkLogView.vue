<template>
  <div class="worklog-view">
    <Teleport to="#tools">
      <button class="btn btn-ghost" @click="exportCsv">
        <HubIcon name="export" />导出报告
      </button>
    </Teleport>
    <div v-if="loadError" class="alert" role="alert">
      日志加载失败 <button @click="fetchLogs">
        重试
      </button>
    </div>

    <div class="worklog-content">
      <aside class="content-left">
        <div class="card log-form-card">
          <div class="card-title">
            新建日志
          </div>
          <el-form label-position="top" :disabled="saving" @submit.prevent>
            <div class="form-row">
              <el-form-item label="日期">
                <el-date-picker
                  v-model="logDate"
                  type="date"
                  format="YYYY-MM-DD"
                  value-format="YYYY-MM-DD"
                  style="width: 100%"
                />
              </el-form-item>
              <el-form-item label="关联任务">
                <el-select
                  v-model="logForm.taskId"
                  placeholder="选择任务 (可选)"
                  clearable
                  filterable
                  style="width: 100%"
                >
                  <el-option
                    v-for="task in taskStore.tasks"
                    :key="task.id"
                    :label="task.title"
                    :value="String(task.taskId || task.id)"
                  />
                </el-select>
              </el-form-item>
            </div>

            <el-form-item label="今日进展" required>
              <el-input v-model="logForm.todayProgress" type="textarea" :rows="3" placeholder="完成了哪些具体工作？" />
            </el-form-item>

            <el-form-item label="明日计划">
              <el-input v-model="logForm.tomorrowPlan" type="textarea" :rows="2" placeholder="下一步的核心目标..." />
            </el-form-item>

            <el-form-item label="风险与阻碍">
              <el-input v-model="logForm.blockers" type="textarea" :rows="2" placeholder="是否有进度卡点？" />
            </el-form-item>

            <div class="form-actions">
              <button :disabled="saving" class="btn btn-ghost" @click="handleReset">
                重置
              </button>
              <button class="btn btn-primary" :disabled="saving" @click="handleSaveLog">
                {{ saving ? '保存中...' : '提交日志' }}
              </button>
            </div>
          </el-form>
        </div>

        <div class="card stats-card">
          <div class="card-title">
            汇总统计
          </div>
          <div class="stats-grid">
            <div class="stat-box">
              <span class="stat-val">{{ logs.length }}</span>
              <span class="stat-lab">总日志数</span>
            </div>
            <div class="stat-box">
              <span class="stat-val text-danger">{{ riskCount }}</span>
              <span class="stat-lab">风险项</span>
            </div>
            <div class="stat-box">
              <span class="stat-val">{{ uniqueTaskCount }}</span>
              <span class="stat-lab">覆盖任务</span>
            </div>
          </div>
        </div>
      </aside>

      <section class="content-right">
        <div class="history-header">
          <h3 class="card-title">
            历史记录
          </h3>
          <el-date-picker
            v-model="filterDate"
            type="date"
            placeholder="按日期筛选"
            format="YYYY-MM-DD"
            value-format="YYYY-MM-DD"
            clearable
            size="small"
            style="width: 150px"
            @change="fetchLogs"
          />
        </div>

        <div v-loading="loading" class="log-list">
          <div v-if="!loadError && !loading && !logs.length" class="empty-state">
            <span class="empty-icon" />
            <p>{{ filterDate ? '所选日期暂无记录' : '暂无任何日志记录' }}</p>
          </div>

          <div v-for="log in logs" :key="log.id" class="log-item">
            <div class="log-item-header">
              <div class="log-meta">
                <span class="log-date">{{ log.date || log.logDate }}</span>
                <span v-if="log.taskId" class="task-badge">{{ getTaskTitle(log.taskId) }}</span>
              </div>
              <button class="icon-btn" :disabled="saving" aria-label="填入日志" @click="handleEdit(log)">
                <HubIcon name="edit" />
              </button>
            </div>

            <div class="log-item-body">
              <div class="log-chunk">
                <span class="chunk-label">进展</span>
                <p class="chunk-text">
                  {{ log.todayDone || '未记录进展' }}
                </p>
              </div>
              <div class="log-chunk">
                <span class="chunk-label">计划</span>
                <p class="chunk-text">
                  {{ log.tomorrowPlan || '未记录计划' }}
                </p>
              </div>
              <div v-if="log.blockedReason" class="log-chunk risk">
                <span class="chunk-label">风险</span>
                <p class="chunk-text">
                  {{ log.blockedReason }}
                </p>
              </div>
            </div>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch, onMounted } from 'vue'
import { useProjectStore, useTaskStore } from '@/stores'
import type { WorkLog } from '@/types'
import { workLogApi } from '@/api'
import { ElMessage } from 'element-plus'
import dayjs from 'dayjs'

const projectStore = useProjectStore()
const taskStore = useTaskStore()

const logDate = ref(dayjs().format('YYYY-MM-DD'))
const filterDate = ref<string | null>(dayjs().format('YYYY-MM-DD'))
const saving = ref(false)
const loadError = ref(false)
const loading = ref(false)
const logs = ref<WorkLog[]>([])

const logForm = ref({
  taskId: '',
  todayProgress: '',
  tomorrowPlan: '',
  blockers: '',
})

function getTaskTitle(taskId: string) {
  return (
    taskStore.tasks.find((t) => String(t.taskId) === String(taskId) || String(t.id) === String(taskId))?.title || ''
  )
}

let lastRequest = 0
async function fetchLogs() {
  loadError.value = false
  const request = ++lastRequest
  loading.value = true
  try {
    const res = await workLogApi.list(filterDate.value ? { date: filterDate.value } : undefined)
    if (request !== lastRequest) return
    const raw = res.data
    logs.value = (raw as any)?.data ?? (Array.isArray(raw) ? raw : [])
  } catch {
    loadError.value = true
  } finally {
    if (request === lastRequest) loading.value = false
  }
}

async function handleSaveLog() {
  if (!logDate.value) return ElMessage.warning('请选择日志日期')
  if (!logForm.value.todayProgress.trim()) {
    ElMessage.warning('请填写今日进展')
    return
  }
  saving.value = true
  try {
    const userId = localStorage.getItem('memberId') || '匿名用户'
    await workLogApi.create({
      taskId: logForm.value.taskId || null,
      userId: userId,
      logDate: logDate.value,
      todayDone: logForm.value.todayProgress,
      tomorrowPlan: logForm.value.tomorrowPlan,
      blockedReason: logForm.value.blockers || null,
    })
    ElMessage.success('日志已保存')
    handleReset()
    await fetchLogs()
  } catch (e: any) {
    // 后端返回了明确原因（如“该日期工作日志已存在”）时直接展示，否则用通用文案。
    const reason = e instanceof Error ? e.message.trim() : ''
    ElMessage.error(reason && reason !== 'Network Error' ? reason : '保存失败')
  } finally {
    saving.value = false
  }
}

function handleReset() {
  logForm.value = { taskId: '', todayProgress: '', tomorrowPlan: '', blockers: '' }
  logDate.value = dayjs().format('YYYY-MM-DD')
}

function handleEdit(log: WorkLog) {
  if (Object.values(logForm.value).some(Boolean) && !confirm('用这条日志覆盖正在填写的内容？')) return
  logForm.value = {
    taskId: String(log.taskId || ''),
    todayProgress: log.todayDone || '',
    tomorrowPlan: log.tomorrowPlan || '',
    blockers: log.blockedReason || '',
  }
  logDate.value = log.date || (log as any).logDate
  document.querySelector('.log-form-card')?.scrollIntoView({ block: 'start' })
}

const riskCount = computed(
  () =>
    logs.value.filter((l) => l.currentStatus === '有风险' || l.currentStatus === '已阻塞' || l.blockedReason).length,
)
const uniqueTaskCount = computed(() => new Set(logs.value.filter((l) => l.taskId).map((l) => l.taskId)).size)

function exportCsv() {
  if (!logs.value.length) {
    ElMessage.warning('暂无日志可导出')
    return
  }
  const header = ['日期', '关联任务', '今日进展', '明日计划', '阻碍风险']
  const rows = logs.value.map((l) => [
    l.date || l.logDate || '',
    getTaskTitle(String(l.taskId || '')),
    (l.todayDone || '').replace(/\n/g, ' '),
    (l.tomorrowPlan || '').replace(/\n/g, ' '),
    (l.blockedReason || '').replace(/\n/g, ' '),
  ])
  const csv = [header, ...rows].map((r) => r.map((c) => `"${String(c).replace(/"/g, '""')}"`).join(',')).join('\n')
  const blob = new Blob(['\uFEFF' + csv], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `工作日志_${dayjs().format('YYYYMMDD')}.csv`
  a.click()
  URL.revokeObjectURL(url)
  ElMessage.success('导出成功')
}

onMounted(fetchLogs)
watch(
  () => projectStore.currentProjectId,
  () => {
    logForm.value.taskId = ''
    fetchLogs()
  },
)
</script>
