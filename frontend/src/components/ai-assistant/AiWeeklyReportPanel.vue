<template>
  <section class="weekly-report" aria-labelledby="weekly-report-title">
    <header class="weekly-heading">
      <div>
        <h2 id="weekly-report-title" ref="heading" tabindex="-1">项目周报</h2>
        <p>{{ projectName }} · 周一至周日（北京时间）</p>
      </div>
      <ElButton text size="small" @click="store.closeWeeklyReport()">返回聊天</ElButton>
    </header>
    <p class="weekly-note">在任务舱内汇总项目数据，可编辑、可复制，不会外发或自动保存。</p>
    <form class="weekly-controls" @submit.prevent="generate">
      <div class="weekly-fields">
        <label for="weekly-start">周起始日</label>
        <ElDatePicker
          id="weekly-start"
          v-model="weekStart"
          type="date"
          aria-label="周起始日"
          format="YYYY-MM-DD"
          value-format="YYYY-MM-DD"
          :clearable="false"
          :disabled-date="disabledDate"
        />
        <span id="weekly-audience">报告对象</span>
        <ElSegmented v-model="audience" class="mac-segmented" aria-labelledby="weekly-audience" :options="audiences" />
      </div>
      <div class="weekly-actions">
        <ElButton type="primary" native-type="submit" :loading="loading" :disabled="!validWeek">
          生成周报预览
        </ElButton>
        <ElButton v-if="loading" @click="cancel">取消生成</ElButton>
      </div>
    </form>
    <p v-if="!validWeek" class="weekly-message" role="alert">请选择 2000-01-10 至本周之间的周一。</p>
    <p v-if="error" class="weekly-message" role="alert">{{ error }}</p>
    <p v-if="loading" class="weekly-note" role="status">正在汇总项目数据…</p>

    <template v-if="report">
      <div class="weekly-summary">
        <strong>{{ report.weekStart }} 至 {{ report.weekEnd }}</strong>
        <span
          >所选周完成 {{ report.comparison.delivered }} 项 · 前一周完成
          {{ report.comparison.previousDelivered }} 项</span
        >
      </div>
      <p v-if="report.weekStart === currentMonday()" class="weekly-note">
        本周尚未结束：完成数截至生成时，不宜与完整的上周直接比较增减。
      </p>
      <details v-if="report.warnings.length" class="weekly-disclosure" :key="report.weekStart + report.audience">
        <summary tabindex="0">数据口径与限制（{{ report.warnings.length }}）</summary>
        <ul class="weekly-warnings" aria-label="数据说明">
          <li v-for="(warning, index) in report.warnings" :key="index">{{ warning }}</li>
        </ul>
      </details>
      <label for="weekly-draft" class="weekly-label">周报草稿</label>
      <ElInput id="weekly-draft" v-model="draft" type="textarea" :rows="8" aria-label="周报草稿" />
      <div class="weekly-actions">
        <ElButton :disabled="!draft.trim()" @click="copy">复制周报</ElButton>
        <span v-if="copyStatus" class="weekly-note" role="status">{{ copyStatus }}</span>
      </div>

      <div class="weekly-evidence">
        <h3>任务依据</h3>
        <details v-for="section in report.sections" :key="section.key">
          <summary tabindex="0">{{ section.title }}（{{ section.items.length }}）</summary>
          <ul v-if="section.items.length">
            <li v-for="item in section.items" :key="item.taskId">
              <button
                type="button"
                class="weekly-task"
                :aria-label="'查看任务：' + item.title"
                @click="viewTask(item.taskId)"
              >
                {{ item.title }}
              </button>
              <p v-if="item.detail">{{ item.detail }}</p>
            </li>
          </ul>
          <p v-else class="weekly-note">暂无任务</p>
        </details>
      </div>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { ElButton, ElDatePicker, ElInput, ElSegmented } from 'element-plus'
import { aiApi, type WeeklyReportAudience, type WeeklyReportPreview } from '@/api/ai'
import { useProjectStore } from '@/stores'
import { useAiAssistantStore } from '@/stores/aiAssistant'

const store = useAiAssistantStore()
const projects = useProjectStore()
const scope = store.weeklyReportScope
const projectId = store.projectId
const projectName = computed(() => projects.projects.find((p) => p.projectId === projectId)?.name || '当前项目')
const heading = ref<HTMLElement>()
const dateFormatter = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
})
function beijingDate() {
  const parts = new Map(dateFormatter.formatToParts(new Date()).map((part) => [part.type, part.value]))
  return [parts.get('year'), parts.get('month'), parts.get('day')].join('-')
}
function currentMonday() {
  const day = new Date(beijingDate() + 'T00:00:00Z')
  day.setUTCDate(day.getUTCDate() - ((day.getUTCDay() + 6) % 7))
  return day.toISOString().slice(0, 10)
}
const earliestMonday = '2000-01-10'
const weekStart = ref(currentMonday())
const audience = ref<WeeklyReportAudience>('team')
const audiences = [
  { label: '团队', value: 'team' },
  { label: '管理层', value: 'leadership' },
]
const validWeek = computed(() => {
  const value = weekStart.value
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false
  const day = new Date(value + 'T00:00:00Z')
  return (
    day.getUTCDay() === 1 &&
    day.toISOString().slice(0, 10) === value &&
    value >= earliestMonday &&
    value <= currentMonday()
  )
})
function disabledDate(date: Date) {
  const localDate = [
    date.getFullYear(),
    String(date.getMonth() + 1).padStart(2, '0'),
    String(date.getDate()).padStart(2, '0'),
  ].join('-')
  return date.getDay() !== 1 || localDate < earliestMonday || localDate > currentMonday()
}
const report = ref<WeeklyReportPreview>()
const draft = ref('')
const loading = ref(false)
const error = ref('')
const copyStatus = ref('')
let active: AbortController | undefined
function scoped() {
  return store.open && store.weeklyReportOpen && store.canWeeklyReport && store.weeklyReportScope === scope
}
function cancel() {
  active?.abort()
  active = undefined
  loading.value = false
}
function invalidate() {
  cancel()
  report.value = undefined
  draft.value = ''
  error.value = ''
  copyStatus.value = ''
}
watch([weekStart, audience], invalidate, { flush: 'sync' })
watch(
  () => [store.weeklyReportScope, store.weeklyReportOpen, store.open] as const,
  () => {
    if (!scoped()) invalidate()
  },
  { flush: 'sync' },
)

async function generate() {
  if (!scoped() || !validWeek.value || loading.value) return
  invalidate()
  const controller = new AbortController()
  active = controller
  loading.value = true
  const request = { projectId, weekStart: weekStart.value, audience: audience.value }
  try {
    const { data } = await aiApi.weeklyReportPreview(request, controller.signal)
    if (active !== controller || !scoped()) return
    if (
      !data ||
      data.projectId !== projectId ||
      data.weekStart !== request.weekStart ||
      data.audience !== request.audience
    ) {
      error.value = '返回的周报与当前选择不一致，请重新生成。'
      return
    }
    report.value = data
    draft.value = data.markdown
  } catch {
    if (active === controller && scoped()) error.value = '暂时无法生成项目周报，请确认有项目查看权限后重试。'
  } finally {
    if (active === controller) cancel()
  }
}

async function copy() {
  if (!scoped() || !report.value || !draft.value.trim()) return
  const current = report.value
  try {
    await navigator.clipboard.writeText(draft.value)
    if (scoped() && report.value === current) copyStatus.value = '已复制到剪贴板'
  } catch {
    if (scoped() && report.value === current) copyStatus.value = '无法访问剪贴板，请选中草稿手动复制。'
  }
}

function viewTask(taskId: string) {
  if (
    scoped() &&
    taskId &&
    report.value?.sections.some((section) => section.items.some((item) => item.taskId === taskId))
  ) {
    store.openTask(taskId)
  }
}

onMounted(() => heading.value?.focus())
onUnmounted(cancel)
</script>

<style scoped>
.weekly-report {
  display: grid;
  flex: 1;
  min-height: 0;
  align-content: start;
  gap: 10px;
  overflow-y: auto;
  padding: 14px 16px 18px;
  color: var(--text);
  font-size: 13px;
  overflow-wrap: anywhere;
}
.weekly-heading,
.weekly-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.weekly-heading {
  justify-content: space-between;
}
.weekly-heading h2 {
  margin: 0;
  font-size: 16px;
}
.weekly-heading p,
.weekly-note,
.weekly-evidence li p {
  margin: 4px 0 0;
  color: var(--text-secondary);
}
.weekly-controls {
  display: grid;
  gap: 10px;
}
.weekly-fields {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  align-items: center;
  gap: 8px 12px;
}
.weekly-fields :deep(.el-date-editor) {
  width: min(180px, 100%);
}
.weekly-fields :deep(.el-segmented) {
  justify-self: start;
}
.weekly-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}
.weekly-summary {
  display: grid;
  gap: 4px;
}
.weekly-summary span {
  color: var(--text-secondary);
}
.weekly-warnings {
  margin: 6px 0 0;
  padding: 8px 12px 8px 28px;
  background: var(--surface-3);
  border-radius: 8px;
}
.weekly-message {
  margin: 0;
  color: var(--el-color-danger);
}
.weekly-label,
.weekly-evidence h3 {
  font-size: 13px;
  font-weight: 650;
  margin: 0;
}
.weekly-evidence details {
  padding: 8px 0;
  border-bottom: 1px solid var(--border);
}
.weekly-disclosure summary,
.weekly-evidence summary {
  cursor: pointer;
}
.weekly-evidence ul {
  display: grid;
  gap: 8px;
  padding-left: 16px;
  margin: 8px 0 0;
}
.weekly-task {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary);
  text-align: left;
  text-decoration: underline;
  text-underline-offset: 2px;
}
</style>
