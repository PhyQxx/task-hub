<template>
  <section class="ai-card" :class="{ expired }" aria-label="任务预览">
    <header class="ai-card-head">
      <HubIcon :name="committed ? 'check' : 'magic'" :size="17" />
      <strong>{{ title }}</strong>
      <span class="ai-tag" :class="tagClass">{{ tag }}</span>
    </header>

    <div v-if="expired" class="ai-expired-note">
      <HubIcon name="clock" :size="14" />
      <span>{{ card.reason }}</span>
      <button type="button" class="ai-card-btn" @click="emit('regenerate')">
        重新生成
      </button>
    </div>

    <template v-else>
      <ol class="ai-draft-list ai-card-body">
        <li v-for="(task, index) in card.draft.tasks" :key="task.tempId" :class="{ committed }">
          <span>{{ committed ? '' : `T${index + 1}` }}</span>
          <span>
            <template v-if="committed && card.taskIds?.[index]">
              <button
                type="button"
                class="ai-source"
                :title="'打开任务 ' + card.taskIds[index]"
                @click="emit('open-task', card.taskIds[index])"
              >
                <HubIcon name="gantt" :size="14" />{{ card.taskIds[index] }}
              </button>
              <span>{{ task.title }}</span>
            </template>
            <template v-else>
              {{ task.title }}
              <p v-if="task.description">{{ task.description }}</p>
              <small>{{ meta(task) }}</small>
              <small v-if="task.startDate || task.endDate">
                {{ task.startDate || '未设开始日期' }} → {{ task.endDate || '未设截止日期' }}
              </small>
              <small v-if="task.dependsOnTempIds?.length">完成前置任务后开始：{{ dependsOn(task) }}</small>
            </template>
          </span>
        </li>
      </ol>
      <p v-if="!committed && card.draft.mode === 'rules'" class="ai-card-note">
        本次没有使用模型，仅按本地规则拆解。请核对后再确认。
      </p>
      <p v-if="!committed && card.error" class="ai-card-note warning" role="alert">
        {{ card.error }}
      </p>
      <div v-if="!committed" class="ai-card-foot">
        <span class="ai-when">有效期至 {{ expiry }}</span>
        <button
          v-if="card.status === 'pending'"
          type="button"
          class="ai-card-btn quiet"
          :disabled="card.committing"
          @click="emit('drop')"
        >
          放弃
        </button>
        <button
          type="button"
          class="ai-card-btn primary lg"
          :disabled="card.committing"
          @click="emit('commit')"
        >
          {{ commitLabel }}
        </button>
      </div>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { DraftTask } from '@/api/aiWorkspace'
import { useMemberStore } from '@/stores'
import type { AiCardDraft } from '@/stores/aiAssistant'
import { DRAFT_PRIORITIES, expiryLabel } from '@/composables/useTaskDraft'

const props = defineProps<{ card: AiCardDraft }>()
const emit = defineEmits<{
  commit: []
  drop: []
  regenerate: []
  'open-task': [taskId: string]
}>()
const members = useMemberStore()

const committed = computed(() => props.card.status === 'committed')
const expired = computed(() => props.card.status === 'expired')
const count = computed(() => props.card.draft.tasks.length)
const title = computed(() =>
  committed.value ? `已创建 ${count.value} 项任务` : expired.value ? '任务预览' : `任务预览 · ${count.value} 项`,
)
const tag = computed(() =>
  committed.value ? '已完成' : expired.value ? '已失效' : props.card.status === 'uncertain' ? '待核对' : '需确认',
)
const tagClass = computed(() => (committed.value ? 'ok' : expired.value ? 'off' : 'confirm'))
const expiry = computed(() => expiryLabel(props.card.draft.expiresAt))
const commitLabel = computed(() =>
  props.card.committing
    ? '正在创建…'
    : props.card.status === 'uncertain'
      ? '核对上次确认结果'
      : `确认创建 ${count.value} 项`,
)

function memberName(id?: string) {
  return id ? members.members.find((member) => member.memberId === id)?.nickname || '已指定负责人' : '未分配'
}
function meta(task: DraftTask) {
  return [
    DRAFT_PRIORITIES[task.priority || ''] || '普通优先级',
    memberName(task.assigneeId),
    task.estimatedHours != null ? `预计 ${task.estimatedHours} 小时` : '',
  ]
    .filter(Boolean)
    .join(' · ')
}
function dependsOn(task: DraftTask) {
  return (task.dependsOnTempIds || [])
    .map((id) => props.card.draft.tasks.find((item) => item.tempId === id)?.title || '前置任务')
    .join('、')
}
</script>
