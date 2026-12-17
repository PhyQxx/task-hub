<template>
  <el-dialog
    :model-value="visible"
    title="智能排程预览"
    width="min(640px, calc(100vw - 24px))"
    :show-close="!submitting"
    :close-on-click-modal="false"
    :close-on-press-escape="!submitting"
    @update:model-value="emit('update:visible', $event)"
  >
    <p class="schedule-note">{{ projectName || '请先在顶部选择单个项目' }} · 每次最多选 20 项，只推荐负责人，不更改日期。</p>
    <el-alert v-if="error" :title="error" type="warning" show-icon :closable="false" />
    <el-select
      v-if="projectId"
      v-model="selectedIds"
      multiple
      filterable
      collapse-tags
      :multiple-limit="20"
      :disabled="loading || submitting || uncertain"
      aria-label="选择待排程任务"
      placeholder="选择本项目的未完成任务"
    >
      <el-option v-for="task in candidates" :key="task.id" :label="task.title" :value="String(task.taskId || task.id)" />
    </el-select>
    <el-empty v-if="projectId && !candidates.length" description="没有可排程的未完成任务" :image-size="50" />
    <section v-if="preview" class="ai-schedule-preview" aria-label="负责人变更预览">
      <div class="schedule-summary">
        <el-tag size="small" type="info">{{ preview.mode === 'model' ? '模型辅助排序' : '规则推荐' }}</el-tag>
        <span>可应用 {{ changesCount }} 项；不合适的任务保持原样。</span>
      </div>
      <ul class="schedule-result">
        <li v-for="item in preview.items" :key="item.taskId">
          <strong>{{ item.title }}</strong>
          <p>{{ existingAssignee(item.taskId) }} → {{ item.assigneeName || (item.assigneeId ? '推荐成员' : '保持原样') }}</p>
          <p>{{ item.reason }}</p>
        </li>
      </ul>
    </section>
    <template #footer>
      <el-button :disabled="submitting" @click="emit('update:visible', false)">关闭</el-button>
      <el-button v-if="!uncertain" :disabled="!selectedIds.length || submitting" :loading="loading" @click="generate">生成推荐</el-button>
      <el-button v-if="preview && changesCount" type="primary" :loading="submitting" @click="commit">
        {{ uncertain ? '核对上次确认结果' : '确认应用推荐' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { aiApi, aiErrorText, type SchedulePreview } from '@/api/ai'
import { useAuthStore, useMemberStore, useTaskStore } from '@/stores'

const props = defineProps<{ visible: boolean; projectId: string; projectName: string }>()
const emit = defineEmits<{ 'update:visible': [visible: boolean]; applied: [] }>()
const auth = useAuthStore()
const tasks = useTaskStore()
const members = useMemberStore()
const selectedIds = ref<string[]>([])
const preview = ref<SchedulePreview>()
const loading = ref(false)
const submitting = ref(false)
const uncertain = ref(false)
const assigneeSnapshot = ref<Record<string, { id?: string; name?: string }>>({})
const error = ref('')
let active: AbortController | undefined
let generation = 0
const candidates = computed(() => tasks.tasks.filter((t) => t.projectId === props.projectId && t.status !== 'DONE'))
const changesCount = computed(() => preview.value?.items.filter((item) => {
  return !!item.assigneeId && item.assigneeId !== assigneeSnapshot.value[item.taskId]?.id
}).length || 0)

function existingAssignee(id: string) {
  const before = assigneeSnapshot.value[id]
  return before?.name || members.members.find((m) => m.memberId === before?.id)?.nickname || '未分配'
}
function clear() {
  generation++
  active?.abort()
  active = undefined
  preview.value = undefined
  assigneeSnapshot.value = {}
  error.value = ''
  loading.value = false
  uncertain.value = false
  submitting.value = false
}
function clearSelection() {
  selectedIds.value = []
  clear()
}
async function generate() {
  if (!props.projectId || !selectedIds.value.length || loading.value || submitting.value || uncertain.value) return
  clear()
  const request = new AbortController()
  active = request
  loading.value = true
  const project = props.projectId
  const initial = Object.fromEntries(candidates.value.map((t) => [String(t.taskId || t.id), { id: t.assigneeId, name: t.assigneeName }]))
  try {
    const { data } = await aiApi.schedulePreview(project, [...selectedIds.value], request.signal)
    if (active === request) {
      if (data?.projectId !== project || !data.previewId || !Array.isArray(data.items)) throw new Error('Invalid preview')
      assigneeSnapshot.value = initial
      preview.value = data
    }
  } catch (err) {
    if (active === request) error.value = aiErrorText(err, '无法生成排程推荐。原任务未修改。')
  } finally {
    if (active === request) {
      active = undefined
      loading.value = false
    }
  }
}
async function commit() {
  if (!preview.value || !changesCount.value || submitting.value) return
  const stamp = generation
  submitting.value = true
  error.value = ''
  try {
    const { data } = await aiApi.scheduleCommit(props.projectId, preview.value.previewId)
    if (stamp !== generation) return
    ElMessage.success(`已应用 ${data.taskIds.length} 条排程推荐`)
    emit('applied')
    emit('update:visible', false)
  } catch (err) {
    if (stamp !== generation) return
    const status = (err as { status?: number })?.status
    if (status === 409 || status === 404 || status === 410) {
      preview.value = undefined
      uncertain.value = false
      error.value = '预览已失效或任务有变更。请重新生成并检查。'
    } else if (status === 400 || status === 403 || status === 503) {
      error.value = aiErrorText(err, '无法应用这份预览。')
    } else {
      uncertain.value = true
      error.value = '暂未确认上次结果。请使用同一预览核对，不要重新生成。'
    }
  } finally {
    if (stamp === generation) submitting.value = false
  }
}

watch(selectedIds, () => { if (preview.value && !submitting.value && !uncertain.value) clear() }, { flush: 'sync' })
watch(() => [props.projectId, auth.memberId, auth.isAdmin], () => {
  clearSelection()
  if (props.visible) emit('update:visible', false)
}, { flush: 'sync' })
watch(() => props.visible, (visible) => { if (!visible) clearSelection() })
onBeforeUnmount(clear)
</script>

<style scoped>
.schedule-note { color: var(--text-secondary); margin-bottom: 12px; }
.ai-schedule-preview { margin-top: 12px; }
.schedule-summary { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; color: var(--text-secondary); }
.schedule-result { list-style: none; max-height: 44dvh; overflow: auto; }
.schedule-result li { border-bottom: 1px solid var(--border); padding: 10px 0; overflow-wrap: anywhere; }
.schedule-result li p { color: var(--text-secondary); }
</style>
