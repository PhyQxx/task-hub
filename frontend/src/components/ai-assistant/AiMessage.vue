<template>
  <p v-if="message.role === 'system'" class="ai-sys">
    {{ message.text }}
  </p>
  <article v-else class="ai-msg" :class="[message.role, { pending: message.pending, error: message.error }]">
    <span class="ai-msg-avatar" aria-hidden="true">
      <template v-if="initial">{{ initial }}</template>
      <HubIcon v-else :name="message.role === 'user' ? 'member' : 'magic'" :size="14" />
    </span>
    <div class="ai-msg-content">
      <div class="ai-bubble">
        {{ message.text }}
      </div>
      <AiTaskDraftCard
        v-if="draft"
        :card="draft"
        @commit="store.commitDraft(message.id)"
        @drop="store.dropDraft(message.id)"
        @regenerate="store.regenerateDraft(message.id)"
        @open-task="store.openTask"
      />
      <AiRiskCard v-else-if="risk" :items="risk.items" @open-task="store.openTask" />
      <AiWorkLogDraftCard
        v-else-if="worklog"
        :card="worklog"
        @fill="store.fillWorklog(message.id)"
        @redo="store.run('worklog')"
      />
      <AiEstimateCard
        v-else-if="estimate"
        :card="estimate"
        @pick="store.pickEstimate(message.id, $event)"
      />
      <div v-else-if="message.card?.type === 'jump'" class="ai-card ai-jump">
        <span>在甘特图中选择任务并确认负责人，只改负责人、不改日期。</span>
        <button type="button" class="ai-card-btn primary" @click="store.gotoSchedule()">
          去甘特图排程
        </button>
      </div>
      <div v-if="sources.length" class="ai-sources">
        <span class="ai-sources-label">依据</span>
        <button
          v-for="source in sources"
          :key="source.taskId"
          type="button"
          class="ai-source"
          :title="source.label"
          @click="store.openTask(source.taskId)"
        >
          <HubIcon name="gantt" :size="14" />{{ source.label }}
        </button>
      </div>
      <div v-if="message.meta && !message.pending" class="ai-meta">
        {{ message.meta }}
      </div>
    </div>
  </article>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useAuthStore } from '@/stores'
import { useAiAssistantStore, type AiMessage } from '@/stores/aiAssistant'
import AiTaskDraftCard from './cards/AiTaskDraftCard.vue'
import AiRiskCard from './cards/AiRiskCard.vue'
import AiWorkLogDraftCard from './cards/AiWorkLogDraftCard.vue'
import AiEstimateCard from './cards/AiEstimateCard.vue'

const props = defineProps<{ message: AiMessage }>()
const store = useAiAssistantStore()
const auth = useAuthStore()

const initial = computed(() => (props.message.role === 'user' ? auth.nickname?.slice(0, 1) || '' : ''))
const draft = computed(() => (props.message.card?.type === 'draft' ? props.message.card : undefined))
const risk = computed(() => (props.message.card?.type === 'risk' ? props.message.card : undefined))
const worklog = computed(() => (props.message.card?.type === 'worklog' ? props.message.card : undefined))
const estimate = computed(() => (props.message.card?.type === 'estimate' ? props.message.card : undefined))
const sources = computed(() =>
  [...new Map((props.message.sources || []).map((source) => [source.taskId, source])).values()],
)
</script>
