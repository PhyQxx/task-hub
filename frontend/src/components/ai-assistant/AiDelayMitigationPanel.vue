<template>
  <section class="mitigation" aria-label="手动调整负责人试算">
    <p class="mitigation-note">只试算你手动选定的一次转派。不推荐人选，不保存调整；工作量仅按当前项目估算。</p>
    <div class="mitigation-actions">
      <ElButton :loading="pending === 'options'" :disabled="!canLoad || !!pending" @click="loadChoices"
        >加载可调整任务</ElButton
      >
      <ElButton v-if="pending" text @click="cancel">取消应对试算</ElButton>
      <span v-if="pending" role="status">{{ pending === 'options' ? '正在加载可选项…' : '正在试算两个方案…' }}</span>
    </div>
    <p v-if="error" class="mitigation-error" role="alert">{{ error }}</p>
    <template v-if="choices">
      <ul v-if="choices.warnings.length" class="mitigation-warnings" aria-label="可选项说明">
        <li v-for="warning in unique(choices.warnings)" :key="warning">{{ warning }}</li>
      </ul>
      <p v-if="!choices.tasks.length" class="mitigation-note">未发现可调整的未开始下游任务。</p>
      <template v-else>
        <div class="mitigation-fields">
          <label for="delay-target-task">调整任务</label>
          <ElSelect
            id="delay-target-task"
            v-model="targetId"
            aria-label="调整任务"
            placeholder="选择下游任务"
            filterable
          >
            <ElOption v-for="task in choices.tasks" :key="task.taskId" :label="task.title" :value="task.taskId" />
          </ElSelect>
          <template v-if="target">
            <label for="delay-new-assignee">接手成员</label>
            <ElSelect
              id="delay-new-assignee"
              v-model="memberId"
              aria-label="接手成员"
              placeholder="选择项目成员"
              no-data-text="没有其他可选项目成员"
              filterable
            >
              <ElOption
                v-for="member in members"
                :key="member.memberId"
                :label="member.name"
                :value="member.memberId"
              />
            </ElSelect>
          </template>
        </div>
        <p v-if="target" class="mitigation-note">
          当前负责人：{{ target.assigneeName ?? '未知' }} · 剩余工时：{{ hours(target.remainingHours) }}
        </p>
        <ElButton type="primary" :loading="pending === 'preview'" :disabled="!canPreview || !!pending" @click="preview">
          生成应对预览
        </ElButton>
      </template>
    </template>

    <template v-if="result">
      <p v-if="!result.conclusive" class="mitigation-inconclusive" role="status">
        证据不足，无法判断转派是否有帮助。下方仅展示已知信息；未知值不按零计算。
      </p>
      <div class="mitigation-card">
        <h3>调整任务</h3>
        <button
          type="button"
          class="mitigation-link"
          :aria-label="'查看任务：' + result.taskTitle"
          @click="viewTask(result.targetTaskId)"
        >
          {{ result.taskTitle }}
        </button>
        <p>剩余工时：{{ hours(result.remainingHours) }}</p>
        <dl class="mitigation-facts">
          <dt>原负责人</dt>
          <dd>{{ result.originalAssigneeName ?? '未知' }}</dd>
          <dt>接手成员</dt>
          <dd>{{ result.newAssigneeName }}</dd>
          <dt>维持原负责人</dt>
          <dd>{{ date(result.baselineEnd) }}</dd>
          <dt>假设转派后</dt>
          <dd>{{ date(result.mitigatedEnd) }}</dd>
        </dl>
        <p class="mitigation-note">两个完成日期都是按工时和容量推演，并非原排期或承诺。</p>
      </div>
      <div class="mitigation-card">
        <h3>固定里程碑</h3>
        <p v-if="!result.milestones.length">
          {{ result.conclusive ? '在已检查范围内，未发现需要列出的固定里程碑。' : '暂无足够依据给出里程碑日期。' }}
        </p>
        <ul v-else class="mitigation-list">
          <li v-for="item in result.milestones" :key="item.taskId">
            <button
              type="button"
              class="mitigation-link"
              :aria-label="'查看任务：' + item.title"
              @click="viewTask(item.taskId)"
            >
              {{ item.title }}
            </button>
            <dl class="mitigation-facts">
              <dt>固定目标</dt>
              <dd>{{ date(item.targetDate) }}</dd>
              <dt>维持原负责人</dt>
              <dd>{{ milestone(item.baselineDate, item.targetDate) }}</dd>
              <dt>假设转派后</dt>
              <dd>{{ milestone(item.mitigatedDate, item.targetDate) }}</dd>
            </dl>
          </li>
        </ul>
      </div>
      <div class="mitigation-card">
        <h3>项目内工作量</h3>
        <p v-if="result.windowStart && result.windowEnd">
          比较区间：{{ result.windowStart }} 至 {{ result.windowEnd }}
        </p>
        <p v-else class="mitigation-note">比较区间：未知</p>
        <p v-if="!result.loads.length">暂无可核实的工作量。</p>
        <ul v-else class="mitigation-list">
          <li v-for="person in result.loads" :key="person.memberId">
            <strong>{{ person.name }}</strong>
            <dl class="mitigation-facts">
              <dt>每周容量</dt>
              <dd>{{ hours(person.weeklyCapacity) }}</dd>
              <dt>维持原负责人</dt>
              <dd>{{ hours(person.baselineHours) }}</dd>
              <dt>假设转派后</dt>
              <dd>{{ hours(person.mitigatedHours) }}</dd>
            </dl>
          </li>
        </ul>
      </div>
      <ul v-if="result.warnings.length" class="mitigation-warnings" aria-label="应对试算限制">
        <li v-for="warning in unique(result.warnings)" :key="warning">{{ warning }}</li>
      </ul>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElButton, ElOption, ElSelect } from 'element-plus'
import { aiApi, type DelayMitigationOptions, type DelayMitigationPreview } from '@/api/ai'
import { useAiAssistantStore } from '@/stores/aiAssistant'

const props = defineProps<{ taskId: string; delayWorkdays?: number }>()
const store = useAiAssistantStore()
const scope = store.delayImpactScope
const projectId = store.projectId
const choices = ref<DelayMitigationOptions>()
const targetId = ref('')
const memberId = ref('')
const result = ref<DelayMitigationPreview>()
const pending = ref<'options' | 'preview'>()
const error = ref('')
let active: AbortController | undefined

const target = computed(() => choices.value?.tasks.find((item) => item.taskId === targetId.value))
const members = computed(() =>
  (choices.value?.members ?? []).filter((item) => item.memberId !== target.value?.assigneeId),
)
function scoped() {
  return store.open && store.delayImpactOpen && store.canDelayMitigation && store.delayImpactScope === scope
}
const canLoad = computed(
  () =>
    scoped() &&
    !!props.taskId &&
    Number.isInteger(props.delayWorkdays) &&
    props.delayWorkdays! >= 1 &&
    props.delayWorkdays! <= 30,
)
const canPreview = computed(
  () => canLoad.value && !!target.value && members.value.some((item) => item.memberId === memberId.value),
)
function cancel() {
  const controller = active
  active = undefined
  pending.value = undefined
  controller?.abort()
}
function clearPreview() {
  cancel()
  result.value = undefined
  error.value = ''
}
function clearChoices() {
  choices.value = undefined
  targetId.value = ''
  memberId.value = ''
  clearPreview()
}
watch(() => [props.taskId, props.delayWorkdays, scoped()] as const, clearChoices, { flush: 'sync' })
watch(
  targetId,
  () => {
    memberId.value = ''
    clearPreview()
  },
  { flush: 'sync' },
)
watch(memberId, clearPreview, { flush: 'sync' })
onBeforeUnmount(cancel)

function showError(failure: unknown, controller: AbortController) {
  if (active !== controller || !scoped()) return
  const reason = failure as { status?: number; message?: string } | undefined
  error.value =
    (reason?.status && [400, 404, 409, 422].includes(reason.status) && reason.message) ||
    '暂时无法完成应对试算，请重试。'
}
async function loadChoices() {
  const days = props.delayWorkdays
  if (!canLoad.value || days === undefined || pending.value) return
  clearChoices()
  const controller = new AbortController()
  active = controller
  pending.value = 'options'
  const input = { projectId, taskId: props.taskId, delayWorkdays: days }
  try {
    const { data } = await aiApi.delayMitigationOptions(input, controller.signal)
    if (active !== controller || !scoped()) return
    if (!data || data.projectId !== projectId || data.taskId !== input.taskId) {
      error.value = '可选项与当前任务不一致，请重新加载。'
      return
    }
    choices.value = data
  } catch (failure) {
    showError(failure, controller)
  } finally {
    if (active === controller) cancel()
  }
}
async function preview() {
  const days = props.delayWorkdays
  if (!canPreview.value || days === undefined || pending.value) return
  clearPreview()
  const controller = new AbortController()
  active = controller
  pending.value = 'preview'
  const input = {
    projectId,
    taskId: props.taskId,
    delayWorkdays: days,
    targetTaskId: targetId.value,
    newAssigneeId: memberId.value,
  }
  try {
    const { data } = await aiApi.delayMitigationPreview(input, controller.signal)
    if (active !== controller || !scoped()) return
    if (
      !data ||
      data.projectId !== projectId ||
      data.taskId !== input.taskId ||
      data.targetTaskId !== input.targetTaskId
    ) {
      error.value = '结果与当前选择不一致，请重新试算。'
      return
    }
    result.value = data
  } catch (failure) {
    showError(failure, controller)
  } finally {
    if (active === controller) cancel()
  }
}
function unique(values: string[]) {
  return [...new Set(values)]
}
function date(value?: string | null) {
  return value ?? '未知'
}
function hours(value?: number | null) {
  return typeof value === 'number' && Number.isFinite(value) ? value + ' 小时' : '未知'
}
function milestone(value: string | null, target: string | null) {
  return value && target && value > target ? value + '（超过目标）' : date(value)
}
function viewTask(id: string) {
  if (!scoped() || !result.value) return
  if (result.value.targetTaskId === id || result.value.milestones.some((item) => item.taskId === id)) store.openTask(id)
}
</script>

<style scoped>
.mitigation {
  display: grid;
  gap: 10px;
  overflow-wrap: anywhere;
}
.mitigation-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
.mitigation-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}
.mitigation > :deep(.el-button) {
  justify-self: start;
}
.mitigation-fields,
.mitigation-facts {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  align-items: center;
  gap: 6px 12px;
}
.mitigation-card,
.mitigation-warnings,
.mitigation-inconclusive {
  padding: 10px;
  border: 1px solid var(--border);
  border-radius: 8px;
}
.mitigation-card h3,
.mitigation-card p,
.mitigation-note,
.mitigation-error,
.mitigation-facts dd,
.mitigation-inconclusive {
  margin: 0;
}
.mitigation-card h3 {
  margin-bottom: 6px;
  font-size: 13px;
}
.mitigation-card p,
.mitigation-note {
  color: var(--text-secondary);
}
.mitigation-error {
  color: var(--el-color-danger);
}
.mitigation-facts {
  margin: 6px 0;
}
.mitigation-facts dt {
  color: var(--text-secondary);
}
.mitigation-list {
  list-style: none;
  margin: 6px 0 0;
  padding: 0;
}
.mitigation-list li + li {
  border-top: 1px solid var(--border);
  margin-top: 6px;
  padding-top: 6px;
}
.mitigation-warnings {
  margin: 0;
  padding-left: 24px;
  background: var(--surface-3);
}
.mitigation-inconclusive {
  background: var(--surface-3);
}
.mitigation-link {
  text-align: left;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary);
  text-decoration: underline;
  text-underline-offset: 2px;
}
</style>
