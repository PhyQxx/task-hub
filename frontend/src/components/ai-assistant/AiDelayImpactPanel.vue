<template>
  <section class="delay-impact" aria-labelledby="delay-title">
    <header class="delay-heading">
      <div>
        <h2 id="delay-title" ref="heading" tabindex="-1">延期推演</h2>
        <p>{{ projectName }} · 只读模拟</p>
      </div>
      <ElButton text size="small" @click="store.closeDelayImpact()">返回聊天</ElButton>
    </header>
    <p class="delay-note">只推演当前项目内的任务依赖，不修改日期、负责人或里程碑目标。工作日按周一至周五计算。</p>
    <form class="delay-controls" @submit.prevent="generate">
      <div class="delay-fields">
        <label for="delay-task">任务</label>
        <ElSelect
          id="delay-task"
          v-model="taskId"
          aria-label="任务"
          filterable
          clearable
          placeholder="选择任务"
          :loading="tasks.loading"
          :no-data-text="tasks.error || '当前项目没有可供推演的任务'"
        >
          <ElOption v-for="task in taskChoices" :key="task.id" :label="task.title" :value="task.id" />
        </ElSelect>
        <label for="delay-workdays">延期工作日</label>
        <ElInputNumber
          id="delay-workdays"
          v-model="workdays"
          aria-label="延期工作日"
          :step="1"
          :controls="false"
        />
      </div>
      <div class="delay-actions">
        <ElButton type="primary" native-type="submit" :loading="loading" :disabled="!valid"> 生成延期预览 </ElButton>
        <ElButton v-if="loading" @click="cancel">取消推演</ElButton>
      </div>
    </form>
    <p v-if="!validDays" class="delay-error" role="alert">请输入 1 至 30 之间的整数工作日。</p>
    <p v-if="error" class="delay-error" role="alert">{{ error }}</p>
    <p v-if="loading" class="delay-note" role="status">正在推演下游影响…</p>

    <template v-if="report">
      <div class="delay-result">
        <h3>源任务</h3>
        <button
          type="button"
          class="delay-task"
          :aria-label="'查看任务：' + report.source.title"
          @click="viewTask(report.source.taskId)"
        >
          {{ report.source.title }}
        </button>
        <p>开始：{{ range(report.source.originalStart, report.source.projectedStart) }}</p>
        <p>结束：{{ range(report.source.originalEnd, report.source.projectedEnd) }}</p>
      </div>
      <ul v-if="report.warnings.length" class="delay-warnings" aria-label="推演限制">
        <li v-for="(warning, index) in report.warnings" :key="index">{{ warning }}</li>
      </ul>
      <div class="delay-result">
        <h3>受影响任务（{{ report.affected.length }}）</h3>
        <p v-if="!report.affected.length" class="delay-note">在已检查的依赖内，未发现需要推迟的下游任务。</p>
        <ul v-else class="delay-items">
          <li v-for="item in report.affected" :key="item.taskId">
            <button
              type="button"
              class="delay-task"
              :aria-label="'查看任务：' + item.title"
              @click="viewTask(item.taskId)"
            >
              {{ item.title }}
            </button>
            <span class="delay-badge">推迟 {{ item.delayWorkdays }} 工作日</span>
            <p>开始：{{ range(item.originalStart, item.projectedStart) }}</p>
            <p>结束：{{ range(item.originalEnd, item.projectedEnd) }}</p>
            <p v-if="viaNames(item.viaTaskIds)">依赖：{{ viaNames(item.viaTaskIds) }}</p>
          </li>
        </ul>
      </div>
      <div class="delay-result">
        <h3>固定里程碑（{{ report.milestones.length }}）</h3>
        <p v-if="!report.milestones.length" class="delay-note">在已检查的范围内，未发现会超过固定目标的里程碑。</p>
        <ul v-else class="delay-items">
          <li v-for="item in report.milestones" :key="item.taskId">
            <button
              type="button"
              class="delay-task"
              :aria-label="'查看任务：' + item.title"
              @click="viewTask(item.taskId)"
            >
              {{ item.title }}
            </button>
            <span class="delay-badge">超出 {{ item.delayWorkdays }} 工作日</span>
            <p>目标日：{{ item.targetDate }} · 推演日期：{{ item.projectedDate }}</p>
          </li>
        </ul>
      </div>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { ElButton, ElInputNumber, ElOption, ElSelect } from 'element-plus'
import { aiApi, type DelayImpactPreview } from '@/api/ai'
import { useProjectStore, useTaskStore } from '@/stores'
import { useAiAssistantStore } from '@/stores/aiAssistant'

const store = useAiAssistantStore()
const projects = useProjectStore()
const tasks = useTaskStore()
const scope = store.delayImpactScope
const projectId = store.projectId
const projectName = computed(() => projects.projects.find((p) => p.projectId === projectId)?.name || '当前项目')
const heading = ref<HTMLElement>()
const names = computed(
  () =>
    new Map(
      tasks.tasks
        .filter((task) => task.projectId === projectId)
        .map((task) => [String(task.taskId || task.id), task.title]),
    ),
)
const taskChoices = computed(() =>
  tasks.tasks
    .filter((task) => task.projectId === projectId && task.status !== 'DONE')
    .map((task) => ({ id: String(task.taskId || task.id), title: task.title })),
)
const taskId = ref('')
const workdays = ref<number | undefined>(1)
const validTask = computed(() => !!taskId.value && taskChoices.value.some((task) => task.id === taskId.value))
const validDays = computed(
  () =>
    typeof workdays.value === 'number' &&
    Number.isInteger(workdays.value) &&
    workdays.value >= 1 &&
    workdays.value <= 30,
)
const valid = computed(() => validTask.value && validDays.value)
const report = ref<DelayImpactPreview>()
const loading = ref(false)
const error = ref('')
let active: AbortController | undefined

function scoped() {
  return store.open && store.delayImpactOpen && store.canDelayImpact && store.delayImpactScope === scope
}
function cancel() {
  active?.abort()
  active = undefined
  loading.value = false
}
function invalidate() {
  cancel()
  report.value = undefined
  error.value = ''
}
watch([taskId, workdays, validTask], invalidate, { flush: 'sync' })
watch(
  () => [store.delayImpactScope, store.delayImpactOpen, store.open] as const,
  () => {
    if (!scoped()) invalidate()
  },
  { flush: 'sync' },
)

async function generate() {
  if (!scoped() || !valid.value || workdays.value === undefined || loading.value) return
  invalidate()
  const controller = new AbortController()
  active = controller
  loading.value = true
  const request = { projectId, taskId: taskId.value, delayWorkdays: workdays.value }
  try {
    const { data } = await aiApi.delayImpactPreview(request, controller.signal)
    if (active !== controller || !scoped()) return
    if (
      !data ||
      data.projectId !== projectId ||
      data.source?.taskId !== request.taskId ||
      data.delayWorkdays !== request.delayWorkdays
    ) {
      error.value = '返回结果与当前选择不一致，请重新推演。'
      return
    }
    report.value = data
  } catch (failure) {
    if (active !== controller || !scoped()) return
    const reason = failure as { status?: number; message?: string } | undefined
    const explainable = reason && [400, 404, 409, 422].includes(reason.status || 0)
    error.value = (explainable && reason.message) || '暂时无法生成延期预览，请确认有项目查看权限后重试。'
  } finally {
    if (active === controller) cancel()
  }
}

function range(from: string | null, to: string | null) {
  return (from || '未设置') + ' → ' + (to || '未设置')
}
function viaNames(ids: string[]) {
  return (ids || [])
    .map((id) => names.value.get(id))
    .filter(Boolean)
    .join('、')
}
function viewTask(id: string) {
  const current = report.value
  if (
    scoped() &&
    current &&
    (current.source.taskId === id ||
      current.affected.some((item) => item.taskId === id) ||
      current.milestones.some((item) => item.taskId === id))
  )
    store.openTask(id)
}
onMounted(() => heading.value?.focus())
onUnmounted(cancel)
</script>

<style scoped>
.delay-impact {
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
.delay-heading,
.delay-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.delay-heading {
  justify-content: space-between;
}
.delay-heading h2 {
  margin: 0;
  font-size: 16px;
}
.delay-heading p,
.delay-note,
.delay-result p {
  margin: 4px 0 0;
  color: var(--text-secondary);
}
.delay-controls {
  display: grid;
  gap: 10px;
}
.delay-fields {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  align-items: center;
  gap: 8px 12px;
}
.delay-fields :deep(.el-input-number) {
  width: min(125px, 100%);
}
.delay-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}
.delay-result,
.delay-warnings {
  padding: 10px;
  border: 1px solid var(--border);
  border-radius: 8px;
}
.delay-result h3 {
  font-size: 13px;
  font-weight: 650;
  margin: 0 0 6px;
}
.delay-warnings {
  margin: 0;
  padding-left: 26px;
  background: var(--surface-3);
}
.delay-error {
  margin: 0;
  color: var(--el-color-danger);
}
.delay-items {
  list-style: none;
  margin: 0;
  padding: 0;
}
.delay-items li + li {
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px solid var(--border);
}
.delay-task {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary);
  text-align: left;
  text-decoration: underline;
  text-underline-offset: 2px;
}
.delay-badge {
  margin-left: 8px;
  color: var(--text-secondary);
}
</style>
