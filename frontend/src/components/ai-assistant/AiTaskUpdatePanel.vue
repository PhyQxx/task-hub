<template>
  <section class="ai-task-update" aria-labelledby="ai-task-update-title">
    <div class="update-intro">
      <div>
        <h2 id="ai-task-update-title">更新已有任务</h2>
        <p>仅修改进度、状态和阻塞说明。确认前不会保存。</p>
      </div>
      <el-button size="small" text :disabled="store.taskUpdateLocked" @click="store.closeTaskUpdate()"
        >返回聊天</el-button
      >
    </div>

    <section v-if="store.taskUpdateNeedsReview" class="update-card" role="alert">
      <h3>先核对上次更新结果</h3>
      <p>切换项目时上次更新还未确认。请先查看该任务或活动记录，避免重复更新。</p>
      <div class="update-actions"><el-button @click="acknowledge">我已核对，继续</el-button></div>
    </section>

    <form v-else @submit.prevent="preview()">
      <p v-if="bound" class="update-target">
        当前任务：<strong>{{ bound.title }}</strong>
      </p>
      <el-input
        ref="input"
        :model-value="text"
        type="textarea"
        :rows="3"
        :maxlength="500"
        :disabled="committing || uncertain"
        aria-label="更新指令"
        :placeholder="bound ? '例如：进度改为 60%，目前卡在导出接口' : '例如：把「快捷填报」的进度更新到 60%'"
        @update:model-value="edit"
      />
      <div class="update-actions">
        <el-button
          type="primary"
          native-type="submit"
          :disabled="!text.trim() || pending || committing || uncertain"
          :loading="pending"
        >
          {{ previewData ? '重新生成预览' : '生成更新预览' }}
        </el-button>
      </div>
    </form>

    <p v-if="notice" class="update-notice" :role="success ? 'status' : 'alert'">{{ notice }}</p>
    <section
      v-if="previewData?.candidates.length && !previewData.draftId"
      class="update-card"
      aria-label="选择匹配任务"
    >
      <h3>选择要更新的任务</h3>
      <p>找到多个匹配项。请选择任务后再次核对预览。</p>
      <div class="update-candidates">
        <el-button
          v-for="candidate in previewData.candidates"
          :key="candidate.taskId"
          :disabled="pending"
          @click="preview(candidate.taskId)"
        >
          {{ candidate.title }} · {{ candidate.taskId }}
        </el-button>
      </div>
    </section>
    <section v-if="previewData?.draftId && previewData.task" class="update-card" aria-label="任务变更预览">
      <h3>{{ previewData.task.title }}</h3>
      <dl class="update-diff">
        <div v-for="change in previewData.changes" :key="change.field">
          <dt>{{ FIELD_LABELS[change.field] }}</dt>
          <dd>
            <span class="update-before">{{ display(change.field, change.before) }}</span
            ><span aria-label="变为">→</span><strong>{{ display(change.field, change.after) }}</strong>
          </dd>
        </div>
      </dl>
      <p v-if="expiry" class="update-expiry">预览有效至 {{ expiry }}</p>
      <div class="update-actions">
        <el-button type="primary" :disabled="pending || expired || committing" :loading="committing" @click="commit">
          {{ uncertain ? '重试确认同一预览' : '确认更新任务' }}
        </el-button>
        <el-button :disabled="committing || uncertain" @click="cancel">取消预览</el-button>
      </div>
    </section>
  </section>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import { ElButton, ElInput } from 'element-plus'
import { aiApi, type AiTaskUpdateField, type AiTaskUpdatePreview } from '@/api/ai'
import { expiryLabel, msUntilExpiry } from '@/composables/useTaskDraft'
import { useAiAssistantStore } from '@/stores/aiAssistant'

const store = useAiAssistantStore()
const bound = store.taskUpdateTarget
const projectId = store.projectId
const scope = store.taskUpdateScope
const input = ref<InstanceType<typeof ElInput>>()
const text = ref('')
const notice = ref('')
const previewData = ref<AiTaskUpdatePreview>()
const pending = ref(false)
const committing = ref(false)
const uncertain = ref(false)
const expired = ref(false)
const success = ref(false)
const expiry = computed(() => expiryLabel(previewData.value?.expiresAt || ''))
let selected: string | undefined
let controller: AbortController | undefined
let expireTimer: ReturnType<typeof setTimeout> | undefined
let mounted = true

const FIELD_LABELS: Record<AiTaskUpdateField, string> = { progress: '进度', status: '状态', blockedReason: '阻塞说明' }
const STATUS_LABELS: Record<string, string> = {
  TODO: '待处理',
  IN_PROGRESS: '进行中',
  DONE: '已完成',
  BLOCKED: '已阻塞',
}
function display(field: AiTaskUpdateField, value: number | string | null) {
  if (value == null || value === '') return '无'
  if (field === 'progress' && typeof value === 'number') return value + '%'
  if (field === 'status' && typeof value === 'string') return STATUS_LABELS[value] || value
  return String(value)
}
function current() {
  return mounted && store.open && store.taskUpdateOpen && store.canTaskUpdate && store.taskUpdateScope === scope
}
function acknowledge() {
  store.acknowledgeTaskUpdateVerification()
  void nextTick(() => input.value?.focus())
}
function setNotice(message: string, done = false) {
  notice.value = message
  success.value = done
}
function clearTimer() {
  if (expireTimer !== undefined) clearTimeout(expireTimer)
  expireTimer = undefined
}
function invalidate() {
  controller?.abort()
  controller = undefined
  pending.value = false
  previewData.value = undefined
  expired.value = false
  clearTimer()
}
function edit(value: string) {
  if (committing.value || uncertain.value) return
  invalidate()
  selected = undefined
  text.value = value
  setNotice('')
}
function cancel() {
  if (committing.value || uncertain.value) return
  invalidate()
  selected = undefined
  setNotice('已取消预览，没有更新任务。', true)
  input.value?.focus()
}
function message(error: unknown, fallback: string) {
  const status = (error as { status?: number } | undefined)?.status
  if (status === 401 || status === 403) return '登录状态或编辑权限已变化，未能执行。'
  if (status === 503) return '更新任务功能暂不可用。'
  if (status === 429) return '操作过于频繁，请稍后重试。'
  if (status === 400 || status === 404 || status === 409 || status === 422) {
    return error instanceof Error ? error.message : fallback
  }
  return fallback
}
async function preview(taskId = bound?.taskId || selected) {
  const value = text.value.trim()
  if (!current() || store.taskUpdateNeedsReview || pending.value || committing.value || uncertain.value || !value)
    return
  invalidate()
  setNotice('')
  const req = new AbortController()
  controller = req
  pending.value = true
  try {
    const { data } = await aiApi.taskUpdatePreview(
      { projectId, text: value, ...(taskId ? { taskId } : {}) },
      req.signal,
    )
    if (!current() || req.signal.aborted) return
    if (!data || !Array.isArray(data.candidates)) throw new Error('Invalid preview')
    if (data.draftId) {
      if (
        !data.task?.taskId ||
        !data.task.title ||
        !data.expiresAt ||
        !Array.isArray(data.changes) ||
        !data.changes.length ||
        data.changes.some((change) => !Object.prototype.hasOwnProperty.call(FIELD_LABELS, change.field)) ||
        (taskId && data.task.taskId !== taskId)
      )
        throw new Error('Invalid draft')
      selected = taskId
      const expire = () => {
        if (uncertain.value || committing.value) return
        expired.value = true
        setNotice('预览已过期，请重新生成并核对。')
      }
      const ms = msUntilExpiry(data.expiresAt)
      if (ms <= 0) expire()
      else expireTimer = setTimeout(expire, ms)
    } else if (taskId || data.candidates.length === 0) {
      setNotice('未找到可更新的任务。请核对任务名称和更新内容。')
      return
    }
    previewData.value = data
  } catch (error) {
    if (current() && !req.signal.aborted) setNotice(message(error, '无法生成更新预览，请检查指令后重试。'))
  } finally {
    if (controller === req) {
      pending.value = false
      controller = undefined
    }
  }
}
async function commit() {
  const draft = previewData.value
  if (!current() || !draft?.draftId || !draft.task || committing.value || pending.value || expired.value) return
  if (!uncertain.value && msUntilExpiry(draft.expiresAt || '') <= 0) {
    expired.value = true
    setNotice('预览已过期，请重新生成并核对。')
    return
  }
  committing.value = true
  store.taskUpdateCommitState = 'sending'
  setNotice('')
  try {
    const { data } = await aiApi.taskUpdateCommit(draft.draftId)
    if (!data || data.draftId !== draft.draftId || data.taskId !== draft.task.taskId || data.projectId !== projectId)
      throw new Error('Invalid receipt')
    if (!current()) return
    invalidate()
    selected = undefined
    uncertain.value = false
    text.value = ''
    setNotice('已更新「' + draft.task.title + '」。', true)
    store.refreshTasks(projectId)
  } catch (error) {
    if (!current()) return
    const status = (error as { status?: number } | undefined)?.status
    if (status === 404 || status === 409 || status === 410) {
      uncertain.value = false
      invalidate()
      setNotice(status === 409 ? '任务已被修改，请重新生成预览并核对。' : '预览已失效，请重新生成并核对。')
    } else if ([400, 401, 403, 422, 429, 503].includes(status || 0)) {
      setNotice(message(error, '更新未完成，可核对后重试。'))
    } else {
      uncertain.value = true
      clearTimer()
      setNotice('暂时无法确认结果。请重试同一预览，不要重新生成。')
    }
  } finally {
    committing.value = false
    if (current()) store.taskUpdateCommitState = uncertain.value ? 'uncertain' : 'idle'
  }
}

onMounted(() => input.value?.focus())
onUnmounted(() => {
  mounted = false
  clearTimer()
  controller?.abort()
})
</script>

<style scoped>
.ai-task-update {
  overflow: auto;
  min-height: 0;
  padding: 16px;
  flex: 1;
  display: grid;
  align-content: start;
  gap: 14px;
}
.update-intro {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}
.update-intro h2 {
  margin: 0;
  font-size: 16px;
}
.update-intro p,
.update-card p {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--text-secondary, var(--text-muted, #62666e));
}
.update-target {
  margin: 0 0 8px;
  font-size: 13px;
  overflow-wrap: anywhere;
}
.update-card {
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--surface-1);
  padding: 12px;
  min-width: 0;
}
.update-card h3 {
  margin: 0;
  overflow-wrap: anywhere;
  font-size: 14px;
}
.update-actions {
  display: flex;
  gap: 4px;
  flex-wrap: wrap;
  margin-top: 12px;
}
.update-candidates {
  display: grid;
  gap: 6px;
  margin-top: 10px;
}
.update-candidates .el-button {
  width: 100%;
  height: auto;
  min-height: 32px;
  justify-content: flex-start;
  margin: 0;
  text-align: left;
  white-space: normal;
  overflow-wrap: anywhere;
}
.update-diff {
  display: grid;
  margin: 8px 0 0;
  font-size: 13px;
  gap: 8px;
}
.update-diff > div {
  display: grid;
  grid-template-columns: 68px minmax(0, 1fr);
  gap: 8px;
  border-top: 1px solid var(--border);
  padding-top: 8px;
}
.update-diff dd {
  margin: 0;
  display: grid;
  gap: 7px;
  grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
  overflow-wrap: anywhere;
}
.update-before {
  color: var(--text-secondary, var(--text-muted, #62666e));
}
.update-notice {
  margin: 0;
  font-size: 13px;
  overflow-wrap: anywhere;
}
.update-notice[role='alert'] {
  color: var(--danger);
}
</style>
