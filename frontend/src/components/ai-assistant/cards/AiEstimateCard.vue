<template>
  <section class="ai-card" aria-label="工时参考">
    <header class="ai-card-head">
      <HubIcon name="clock" :size="17" />
      <strong>{{ card.title ? `工时参考 · ${card.title}` : '工时参考 · 选择任务' }}</strong>
      <span class="ai-tag read">只读</span>
    </header>
    <div class="ai-card-body">
      <div class="ai-est-pick">
        <select aria-label="选择要估算的任务" :value="card.taskId || ''" :disabled="card.loading" @change="onChange">
          <option value="" disabled>
            选择当前项目的任务
          </option>
          <option v-for="task in candidates" :key="task.id" :value="String(task.taskId || task.id)">
            {{ task.title }}
          </option>
        </select>
        <span class="muted">{{ candidates.length ? '只参考本项目中同标签的已完成任务。' : '当前项目没有可估算的任务。' }}</span>
      </div>
      <template v-if="card.result">
        <div v-if="card.result.medianHours != null" class="ai-est-big">
          <strong>{{ card.result.medianHours }}</strong>
          <span>小时（中位数）</span>
        </div>
        <p class="ai-card-note">
          <template v-if="card.result.medianHours == null">
            可比较的历史样本不足（{{ card.result.samples }} 项），暂不估算。
          </template>
          <template v-else>
            参考区间 {{ card.result.lowHours ?? '—' }}–{{ card.result.highHours ?? '—' }} 小时 ·
            {{ card.result.samples }} 项同标签的已完成任务。不是排期承诺。
          </template>
        </p>
      </template>
      <p v-if="card.loading" class="ai-card-note" role="status">
        正在统计历史工时…
      </p>
      <p v-if="card.error" class="ai-card-note warning" role="alert">
        {{ card.error }}
      </p>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useTaskStore } from '@/stores'
import { useAiAssistantStore, type AiCardEstimate } from '@/stores/aiAssistant'

const props = defineProps<{ card: AiCardEstimate }>()
const emit = defineEmits<{ pick: [taskId: string] }>()
const store = useAiAssistantStore()
const tasks = useTaskStore()

const candidates = computed(() =>
  tasks.tasks.filter((task) => task.projectId === store.projectId && task.status !== 'DONE'),
)
function onChange(e: Event) {
  const value = (e.target as HTMLSelectElement).value
  if (value) emit('pick', value)
}
</script>
