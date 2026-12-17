<template>
  <el-dialog
    :model-value="visible"
    :title="feature === 'decompose' ? '自然语言任务拆解' : '项目助手'"
    width="min(720px, calc(100vw - 24px))"
    :show-close="pending !== 'commit'"
    :close-on-click-modal="false"
    :close-on-press-escape="pending !== 'commit'"
    destroy-on-close
    @update:model-value="emit('update:visible', $event)"
  >
    <div class="workspace-ai">
      <p class="ai-hint">{{ projectName }} · {{ feature === 'decompose' ? '先预览，确认后才建任务' : '只读 · 回答基于当前项目' }}</p>

      <template v-if="feature === 'decompose'">
        <el-input
          v-model="prompt"
          type="textarea"
          :rows="4"
          :maxlength="3000"
          :disabled="pending === 'commit' || uncertainCommit"
          aria-label="任务拆解描述"
          placeholder="输入要做的事。多项任务可以分行列出。"
          show-word-limit
        />
        <p class="ai-hint">若此项目启用了模型增强，任务描述可能发送给已批准的模型。请勿输入密码或密钥。</p>
        <div class="ai-actions">
          <el-button :loading="pending === 'draft'" :disabled="!prompt.trim() || !!pending || uncertainCommit" @click="generate">生成任务预览</el-button>
          <el-button v-if="pending === 'draft'" text @click="cancel">取消生成</el-button>
        </div>
        <el-alert v-if="draft && prompt.trim() !== reviewedPrompt" title="描述已修改，请重新生成预览再确认。" type="info" :closable="false" />
        <section v-if="draft" aria-label="任务拆解预览">
          <div class="ai-heading">
            <strong>任务预览（{{ draft.tasks.length }} 项）</strong>
            <el-tag size="small" type="info">{{ draft.mode === 'model' ? '模型建议' : '规则拆解' }}</el-tag>
            <small v-if="expiryLabel">有效期至 {{ expiryLabel }}</small>
          </div>
          <el-alert v-if="draft.mode === 'rules'" type="warning" show-icon :closable="false"
            title="这次没有使用模型，仅按本地规则拆解。请核对任务后再确认。" />
          <ol class="ai-list">
            <li v-for="task in draft.tasks" :key="task.tempId" class="ai-card">
              <strong>{{ task.title }}</strong>
              <p v-if="task.description">{{ task.description }}</p>
              <p class="ai-hint">
                {{ priorities[task.priority || ''] || '普通优先级' }} · {{ memberName(task.assigneeId) }}
                <template v-if="task.estimatedHours != null"> · 预计 {{ task.estimatedHours }} 小时</template>
              </p>
              <p v-if="task.startDate || task.endDate" class="ai-hint">{{ task.startDate || '未设开始日期' }} → {{ task.endDate || '未设截止日期' }}</p>
              <p v-if="task.dependsOnTempIds?.length" class="ai-hint">完成前置任务后开始：{{ task.dependsOnTempIds.map(draftTaskTitle).join('、') }}</p>
            </li>
          </ol>
        </section>
      </template>

      <template v-else>
        <el-tabs v-model="tab" aria-label="助手功能">
          <el-tab-pane label="项目问答" name="chat">
            <div v-if="turns.length" class="ai-list" aria-label="当前会话" aria-live="polite">
              <article v-for="(turn, index) in turns" :key="index" class="ai-card">
                <strong>{{ turn.question }}</strong>
                <p>{{ turn.answer.answer }}</p>
                <small class="ai-hint">{{ turn.answer.mode === 'model' ? '模型整理' : '规则结果' }}</small>
                <div v-if="turn.answer.sources?.length" class="ai-actions">
                  <el-button v-for="source in turn.answer.sources" :key="source.taskId" link type="primary" @click="viewTask(source.taskId)">{{ source.label }}</el-button>
                </div>
              </article>
            </div>
            <el-alert v-if="pending === 'ask' && streamStatus && !streamText" :title="streamStatus" type="info" :closable="false" />
            <p v-if="pending === 'ask' && streamText" class="ai-card streaming-answer" aria-live="polite">{{ streamText }}</p>
            <el-input v-model="question" type="textarea" :rows="3" :maxlength="500" aria-label="项目问题" placeholder="例如：这个项目有哪些未完成的任务？" show-word-limit />
            <div class="ai-actions ask-actions">
              <el-button type="primary" :loading="pending === 'ask'" :disabled="!question.trim() || !!pending" @click="ask">提问</el-button>
              <el-button v-if="pending === 'ask'" text @click="cancel">停止等待</el-button>
              <el-button v-if="turns.length" :disabled="!!pending" text @click="resetChat">新会话</el-button>
              <el-button v-if="sessionId" :loading="pending === 'delete'" :disabled="!!pending" link type="danger" @click="deleteSession">清除本会话记录</el-button>
            </div>
          </el-tab-pane>

          <el-tab-pane label="历史工时参考" name="estimate">
            <p class="ai-hint">仅参考本项目中可比较的已完成任务，不是排期承诺。</p>
            <div class="ai-actions">
              <el-select v-model="estimateTaskId" filterable clearable aria-label="用于估算的任务" placeholder="选择当前项目的任务" class="estimate-picker">
                <el-option v-for="task in projectTasks" :key="task.id" :label="task.title" :value="String(task.taskId || task.id)" />
              </el-select>
              <el-button :loading="pending === 'estimate'" :disabled="!estimateTaskId || !!pending" @click="estimate">查询参考</el-button>
            </div>
            <el-empty v-if="estimateResult && estimateResult.medianHours == null" description="可比较历史样本不足，暂不估算" :image-size="56" />
            <section v-else-if="estimateResult" class="ai-card" aria-label="工时参考结果">
              <strong>中位数 {{ estimateResult.medianHours }} 小时</strong>
              <p v-if="estimateResult.lowHours != null && estimateResult.highHours != null">参考区间 {{ estimateResult.lowHours }}–{{ estimateResult.highHours }} 小时</p>
              <p class="ai-hint">{{ estimateResult.samples }} 项参考任务</p>
              <div v-if="estimateResult.sources?.length" class="ai-actions">
                <el-button v-for="source in estimateResult.sources" :key="source.taskId" link type="primary" @click="viewTask(source.taskId)">{{ source.label }}</el-button>
              </div>
            </section>
          </el-tab-pane>
        </el-tabs>
      </template>
      <el-alert v-if="error" :title="error" type="warning" :closable="false" show-icon />
    </div>
    <template #footer>
      <el-button :disabled="pending === 'commit'" @click="emit('update:visible', false)">关闭</el-button>
      <el-button v-if="feature === 'decompose' && draft" type="primary" :loading="pending === 'commit'" :disabled="!canCommit" @click="commit">{{ uncertainCommit ? '核对上次确认结果' : '确认创建 ' + draft.tasks.length + ' 项任务' }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { aiErrorText } from '@/api/ai'
import { aiWorkspaceApi, type CopilotAnswer, type TaskDraft, type TaskEstimate } from '@/api/aiWorkspace'
import { openDetail } from '@/composables/useTaskSelection'
import { useAuthStore, useMemberStore, useTaskStore } from '@/stores'

const props = defineProps<{ visible: boolean; projectId: string; projectName: string; feature: 'decompose' | 'copilot'; initialPrompt?: string }>()
const emit = defineEmits<{ 'update:visible': [visible: boolean]; applied: [] }>()
const auth = useAuthStore()
const tasks = useTaskStore()
const members = useMemberStore()
const pending = ref<'draft' | 'commit' | 'ask' | 'estimate' | 'delete'>()
const error = ref('')
let active: AbortController | undefined
const prompt = ref('')
const reviewedPrompt = ref('')
const uncertainCommit = ref(false)
const draft = ref<TaskDraft>()
const tab = ref('chat')
const question = ref('')
const streamStatus = ref('')
const streamText = ref('')
const sessionId = ref<string>()
const turns = ref<{ question: string; answer: CopilotAnswer }[]>([])
const estimateTaskId = ref('')
const estimateResult = ref<TaskEstimate>()
const projectTasks = computed(() => tasks.tasks.filter(task => task.projectId === props.projectId))
const canCommit = computed(() => !!draft.value?.tasks.length && prompt.value.trim() === reviewedPrompt.value && !pending.value)
const expiryLabel = computed(() => {
  const timestamp = Date.parse(draft.value?.expiresAt || '')
  return Number.isFinite(timestamp) ? new Date(timestamp).toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' }) : ''
})
const priorities: Record<string, string> = { LOW: '低优先级', MEDIUM: '中优先级', HIGH: '高优先级', URGENT: '紧急' }

function memberName(id?: string) {
  return id ? members.members.find(member => member.memberId === id)?.nickname || '已指定负责人' : '未分配'
}

function draftTaskTitle(id: string) {
  return draft.value?.tasks.find(task => task.tempId === id)?.title || '前置任务'
}

function cancel() {
  active?.abort()
  active = undefined
  pending.value = undefined
  streamStatus.value = ''
  streamText.value = ''
}

function resetChat() {
  question.value = ''
  sessionId.value = undefined
  turns.value = []
  error.value = ''
}

function reset() {
  cancel()
  resetChat()
  prompt.value = props.visible ? props.initialPrompt || '' : ''
  reviewedPrompt.value = ''
  uncertainCommit.value = false
  draft.value = undefined
  estimateTaskId.value = ''
  estimateResult.value = undefined
  tab.value = 'chat'
}

watch(() => [props.visible, props.projectId, props.feature, auth.memberId, auth.isLoggedIn], reset, { immediate: true, flush: 'sync' })
watch(estimateTaskId, () => {
  if (pending.value === 'estimate') cancel()
  estimateResult.value = undefined
}, { flush: 'sync' })
onBeforeUnmount(cancel)

async function request<T>(
  kind: NonNullable<typeof pending.value>,
  run: (signal: AbortSignal) => Promise<{ data: T }>,
  accept: (data: T) => void,
  onError?: (e: unknown) => string,
) {
  if (pending.value || !props.projectId || !props.visible || !auth.isLoggedIn) return
  const controller = new AbortController()
  active = controller
  pending.value = kind
  error.value = ''
  try {
    const result = await run(controller.signal)
    if (active === controller) accept(result.data)
  } catch (e) {
    if (active === controller) error.value = onError?.(e) || aiErrorText(e, '请求暂不可用，请稍后重试。')
  } finally {
    if (active === controller) {
      active = undefined
      pending.value = undefined
    }
  }
}

function generate() {
  const text = prompt.value.trim()
  if (!text || pending.value || uncertainCommit.value) return
  draft.value = undefined
  const project = props.projectId
  void request('draft', signal => aiWorkspaceApi.decompose(project, text, signal), data => {
    if (!data?.draftId || !Array.isArray(data.tasks) || !data.tasks.length) throw new Error('Invalid draft')
    draft.value = data
    reviewedPrompt.value = text
  })
}

function commit() {
  const id = draft.value?.draftId
  if (!id || !canCommit.value) return
  void request('commit', signal => aiWorkspaceApi.commit(id, signal), data => {
    if (!Array.isArray(data?.taskIds) || !data.taskIds.length) throw new Error('Invalid receipt')
    ElMessage.success('已创建 ' + data.taskIds.length + ' 项任务')
    emit('applied')
    emit('update:visible', false)
  }, e => {
    const status = (e as { status?: number } | null)?.status
    if (status === 404 || status === 409 || status === 410) {
      draft.value = undefined
      uncertainCommit.value = false
      return '任务预览已失效，请重新生成并核对。'
    }
    if (status === 401 || status === 403 || status === 429 || status === 503) {
      return aiErrorText(e, '登录状态已变化，请重新登录。')
    }
    uncertainCommit.value = true
    return '未能确认提交结果。请用同一预览重试，不要重新创建。'
  })
}

function ask() {
  const text = question.value.trim()
  const project = props.projectId
  if (!text) return
  if (pending.value) return
  streamStatus.value = ''
  streamText.value = ''
  void request('ask', signal => aiWorkspaceApi.askStream(project, text, sessionId.value, signal, status => {
    if (!signal.aborted) streamStatus.value = status
  }, line => {
    if (!signal.aborted) streamText.value += (streamText.value ? '\n' : '') + line
  }), data => {
    if (!data || typeof data.answer !== 'string' || !Array.isArray(data.sources)) throw new Error('Invalid answer')
    sessionId.value = data.sessionId || undefined
    turns.value = [...turns.value, { question: text, answer: data }].slice(-10)
    if (question.value.trim() === text) question.value = ''
  })
}

function deleteSession() {
  const id = sessionId.value
  const project = props.projectId
  if (!id) return
  void request('delete', signal => aiWorkspaceApi.deleteSession(project, id, signal), data => {
    if (data !== true) throw new Error('Invalid deletion receipt')
    resetChat()
    ElMessage.success('当前会话记录已清除')
  })
}

function estimate() {
  const id = estimateTaskId.value
  const project = props.projectId
  if (!id) return
  estimateResult.value = undefined
  void request('estimate', signal => aiWorkspaceApi.estimate(project, id, signal), data => {
    if (!data || typeof data.samples !== 'number') throw new Error('Invalid estimate')
    estimateResult.value = data
  })
}

async function viewTask(taskId: string) {
  const project = props.projectId
  const actor = auth.memberId
  emit('update:visible', false)
  await nextTick()
  if (auth.memberId === actor && props.projectId === project) openDetail(taskId, false, project)
}
</script>

<style scoped>
.workspace-ai { display: grid; gap: 12px; }
.ai-hint { color: var(--text-secondary); }
.ai-heading, .ai-actions { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
.ai-heading { margin-bottom: 8px; }
.ask-actions { margin-top: 12px; }
.ai-heading small { color: var(--text-secondary); }
.ai-actions > .el-button { margin: 0; max-width: 100%; }
.ai-actions > .el-button :deep(span) { white-space: normal; text-align: left; overflow-wrap: anywhere; }
.ai-list { list-style: none; display: grid; gap: 8px; margin-bottom: 8px; max-height: 42dvh; overflow: auto; }
.ai-card { background: var(--surface-1); border: 1px solid var(--border); border-radius: 8px; padding: 10px; overflow-wrap: anywhere; }
.ai-card p { margin: 5px 0; white-space: pre-wrap; }
.streaming-answer { white-space: pre-wrap; }
.estimate-picker { width: min(360px, 100%); }
</style>
