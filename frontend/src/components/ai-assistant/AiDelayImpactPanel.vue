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
    <div
      v-if="store.canDelayCompare || store.canDelayMitigation"
      class="delay-actions"
      aria-label="推演方式"
      role="group"
    >
      <ElButton
        size="small"
        :type="mode === 'single' ? 'primary' : 'default'"
        :aria-pressed="mode === 'single'"
        @click="mode = 'single'"
      >
        单方案推演
      </ElButton>
      <ElButton
        v-if="store.canDelayCompare"
        size="small"
        :type="comparing ? 'primary' : 'default'"
        :aria-pressed="comparing"
        @click="mode = 'compare'"
      >
        对比两个方案
      </ElButton>
      <ElButton
        v-if="store.canDelayMitigation"
        size="small"
        :type="mode === 'mitigation' ? 'primary' : 'default'"
        :aria-pressed="mode === 'mitigation'"
        @click="mode = 'mitigation'"
      >
        延期应对建议
      </ElButton>
    </div>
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
        <template v-if="comparing">
          <label for="delay-workdays-a">方案 A 延期工作日</label>
          <ElInputNumber
            id="delay-workdays-a"
            v-model="workdaysA"
            aria-label="方案 A 延期工作日"
            :step="1"
            :controls="false"
          />
          <label for="delay-workdays-b">方案 B 延期工作日</label>
          <ElInputNumber
            id="delay-workdays-b"
            v-model="workdaysB"
            aria-label="方案 B 延期工作日"
            :step="1"
            :controls="false"
          />
        </template>
        <template v-else>
          <label for="delay-workdays">延期工作日</label>
          <ElInputNumber id="delay-workdays" v-model="workdays" aria-label="延期工作日" :step="1" :controls="false" />
        </template>
      </div>
      <div v-if="mode !== 'mitigation'" class="delay-actions">
        <ElButton type="primary" native-type="submit" :loading="loading" :disabled="!valid">
          {{ comparing ? '生成方案对比' : '生成延期预览' }}
        </ElButton>
        <ElButton v-if="loading" @click="cancel">取消推演</ElButton>
      </div>
    </form>
    <p v-if="!validDays" class="delay-error" role="alert">请输入 1 至 30 之间的整数工作日。</p>
    <p v-else-if="comparing && !distinctDays" class="delay-error" role="alert">两个方案的延期工作日必须不同。</p>
    <p v-if="error" class="delay-error" role="alert">{{ error }}</p>
    <p v-if="loading" class="delay-note" role="status">
      {{ comparing ? '正在对比两组延期影响…' : '正在推演下游影响…' }}
    </p>

    <AiDelayMitigationPanel
      v-if="mode === 'mitigation' && store.canDelayMitigation"
      :task-id="validTask ? taskId : ''"
      :delay-workdays="validDays ? workdays : undefined"
    />
    <template v-else-if="comparison">
      <div class="delay-result">
        <h3>源任务</h3>
        <button
          type="button"
          class="delay-task"
          :aria-label="'查看任务：' + comparison.scenarioA.source.title"
          @click="viewTask(comparison.taskId)"
        >
          {{ comparison.scenarioA.source.title }}
        </button>
        <p>原计划完成：{{ comparison.scenarioA.source.originalEnd }}</p>
      </div>
      <div class="delay-compare-summary">
        <div v-for="item in compareOverview" :key="item.label" class="delay-result">
          <h3>{{ item.label }} · {{ item.scenario.delayWorkdays }} 工作日</h3>
          <p>源任务完成：{{ item.scenario.source.projectedEnd }}</p>
          <p>下游受影响 {{ item.scenario.affected.length }} 项</p>
          <p>超出固定目标 {{ item.scenario.milestones.length }} 项</p>
        </div>
      </div>
      <ul v-if="compareWarnings.length" class="delay-warnings" aria-label="对比限制">
        <li v-for="warning in compareWarnings" :key="warning">{{ warning }}</li>
      </ul>
      <div class="delay-result">
        <h3>有差异的任务（{{ comparison.changedTasks.length }}）</h3>
        <p v-if="!comparison.changedTasks.length">在已检查范围内，未发现下游任务完成日期差异。</p>
        <ul v-else class="delay-items">
          <li v-for="item in comparison.changedTasks" :key="item.taskId">
            <button
              type="button"
              class="delay-task"
              :aria-label="'查看任务：' + item.title"
              @click="viewTask(item.taskId)"
            >
              {{ item.title }}
            </button>
            <span class="delay-badge">B 相对 A：{{ signed(item.extraWorkdays) }} 工作日</span>
            <dl class="delay-compare-dates">
              <dt>方案 A</dt>
              <dd>{{ item.scenarioAEnd || '未设置' }}</dd>
              <dt>方案 B</dt>
              <dd>{{ item.scenarioBEnd || '未设置' }}</dd>
            </dl>
          </li>
        </ul>
      </div>
      <div class="delay-result">
        <h3>有差异的固定里程碑（{{ comparison.changedMilestones.length }}）</h3>
        <p v-if="!comparison.changedMilestones.length">在已检查范围内，未发现固定里程碑超期情况的差异。</p>
        <ul v-else class="delay-items">
          <li v-for="item in comparison.changedMilestones" :key="item.taskId">
            <button
              type="button"
              class="delay-task"
              :aria-label="'查看任务：' + item.title"
              @click="viewTask(item.taskId)"
            >
              {{ item.title }}
            </button>
            <p>固定目标日：{{ item.targetDate }}</p>
            <dl class="delay-compare-dates">
              <dt>方案 A</dt>
              <dd>{{ item.scenarioAProjectedDate || '未设置' }} · {{ slip(item.scenarioADelayWorkdays) }}</dd>
              <dt>方案 B</dt>
              <dd>{{ item.scenarioBProjectedDate || '未设置' }} · {{ slip(item.scenarioBDelayWorkdays) }}</dd>
            </dl>
          </li>
        </ul>
      </div>
    </template>

    <template v-else-if="report">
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
import { aiApi, type DelayComparePreview, type DelayImpactPreview } from '@/api/ai'
import { useProjectStore, useTaskStore } from '@/stores'
import { useAiAssistantStore } from '@/stores/aiAssistant'
import AiDelayMitigationPanel from './AiDelayMitigationPanel.vue'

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
const workdaysA = ref<number | undefined>(2)
const workdaysB = ref<number | undefined>(5)
const mode = ref<'single' | 'compare' | 'mitigation'>('single')
const comparing = computed(() => mode.value === 'compare')
const validTask = computed(() => !!taskId.value && taskChoices.value.some((task) => task.id === taskId.value))
function validWorkdays(value: number | undefined): value is number {
  return typeof value === 'number' && Number.isInteger(value) && value >= 1 && value <= 30
}
const validDays = computed(() =>
  comparing.value ? validWorkdays(workdaysA.value) && validWorkdays(workdaysB.value) : validWorkdays(workdays.value),
)
const distinctDays = computed(() => workdaysA.value !== workdaysB.value)
const valid = computed(
  () => validTask.value && validDays.value && (!comparing.value || (store.canDelayCompare && distinctDays.value)),
)
const report = ref<DelayImpactPreview>()
const comparison = ref<DelayComparePreview>()
const compareOverview = computed(() =>
  comparison.value
    ? [
        { label: '方案 A', scenario: comparison.value.scenarioA },
        { label: '方案 B', scenario: comparison.value.scenarioB },
      ]
    : [],
)
const compareWarnings = computed(() => {
  const result = comparison.value
  return result ? [...new Set([...result.warnings, ...result.scenarioA.warnings, ...result.scenarioB.warnings])] : []
})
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
  comparison.value = undefined
  error.value = ''
}
watch([taskId, workdays, workdaysA, workdaysB, validTask, mode], invalidate, { flush: 'sync' })
watch(
  () => store.canDelayCompare,
  (allowed) => {
    if (!allowed && mode.value === 'compare') mode.value = 'single'
  },
  { flush: 'sync' },
)
watch(
  () => [store.delayImpactScope, store.delayImpactOpen, store.open] as const,
  () => {
    if (!scoped()) invalidate()
  },
  { flush: 'sync' },
)

watch(
  () => store.canDelayMitigation,
  (allowed) => {
    if (!allowed && mode.value === 'mitigation') mode.value = 'single'
  },
  { flush: 'sync' },
)

async function generate() {
  if (mode.value === 'mitigation' || !scoped() || !valid.value || loading.value) return
  invalidate()
  const controller = new AbortController()
  active = controller
  loading.value = true
  const compareMode = comparing.value
  try {
    if (compareMode) {
      const daysA = workdaysA.value
      const daysB = workdaysB.value
      if (!store.canDelayCompare || !validWorkdays(daysA) || !validWorkdays(daysB) || daysA === daysB) return
      const request = { projectId, taskId: taskId.value, delayWorkdaysA: daysA, delayWorkdaysB: daysB }
      const { data } = await aiApi.delayComparePreview(request, controller.signal)
      if (active !== controller || !scoped() || !store.canDelayCompare) return
      if (
        !data ||
        data.projectId !== projectId ||
        data.taskId !== request.taskId ||
        !matchesScenario(data.scenarioA, request.taskId, daysA) ||
        !matchesScenario(data.scenarioB, request.taskId, daysB)
      ) {
        error.value = '返回的对比结果与当前选择不一致，请重新推演。'
        return
      }
      comparison.value = data
      return
    }
    if (!validWorkdays(workdays.value)) return
    const request = { projectId, taskId: taskId.value, delayWorkdays: workdays.value }
    const { data } = await aiApi.delayImpactPreview(request, controller.signal)
    if (active !== controller || !scoped()) return
    if (!matchesScenario(data, request.taskId, request.delayWorkdays)) {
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

function matchesScenario(data: DelayImpactPreview | undefined, id: string, days: number): data is DelayImpactPreview {
  return !!data && data.projectId === projectId && data.source?.taskId === id && data.delayWorkdays === days
}
function signed(value: number) {
  return value > 0 ? '+' + value : String(value)
}
function slip(value: number) {
  return value > 0 ? '超出 ' + value + ' 工作日' : '未超出目标'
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
  const compared = comparison.value
  if (!scoped()) return
  if (
    compared &&
    store.canDelayCompare &&
    (compared.taskId === id ||
      compared.changedTasks.some((item) => item.taskId === id) ||
      compared.changedMilestones.some((item) => item.taskId === id))
  ) {
    store.openTask(id)
    return
  }
  if (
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
.delay-compare-summary {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}
.delay-compare-dates {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  column-gap: 10px;
  row-gap: 4px;
  margin: 6px 0 0;
  color: var(--text-secondary);
}
.delay-compare-dates dd {
  margin: 0;
}
@media (max-width: 330px) {
  .delay-compare-summary {
    grid-template-columns: 1fr;
  }
}
</style>
