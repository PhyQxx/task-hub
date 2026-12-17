<template>
  <section class="ai-card" aria-label="日志草稿">
    <header class="ai-card-head">
      <HubIcon name="worklog" :size="17" />
      <strong>日志草稿 · {{ shortDate }}</strong>
      <span class="ai-tag">{{ modeLabel }}</span>
    </header>
    <div class="ai-card-body">
      <template v-if="fields.length">
        <div v-for="field in fields" :key="field.key" class="ai-logf">
          <strong>{{ field.label }}</strong>
          <p>{{ field.text }}</p>
        </div>
      </template>
      <p v-else class="ai-card-note ai-card-note-padded">
        没有找到你在这个项目和日期的可用记录，不生成推测内容。
      </p>
    </div>
    <div class="ai-card-foot">
      <span class="ai-when">{{ sourceCount ? `依据 ${sourceCount} 条记录 · 填入后仍要手动提交` : '' }}</span>
      <button type="button" class="ai-card-btn quiet" @click="emit('redo')">
        重新生成
      </button>
      <button v-if="fields.length" type="button" class="ai-card-btn primary lg" @click="emit('fill')">
        <HubIcon name="worklog" :size="14" />填入工作日志
      </button>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { AiCardWorklog } from '@/stores/aiAssistant'

const props = defineProps<{ card: AiCardWorklog }>()
const emit = defineEmits<{ fill: []; redo: [] }>()

const modeLabel = computed(
  () =>
    ({ model: '模型整理', rules: '规则草稿', no_data: '无记录' })[props.card.draft.mode] || '规则草稿',
)
const fields = computed(() =>
  [
    { key: 'todayDone', label: '今日进展', text: props.card.draft.todayDone },
    { key: 'tomorrowPlan', label: '明日计划（建议）', text: props.card.draft.tomorrowPlan },
    { key: 'blockedReason', label: '风险与阻碍', text: props.card.draft.blockedReason },
  ].filter((field) => field.text),
)
const sourceCount = computed(() => props.card.draft.sources.length)
const shortDate = computed(() => props.card.logDate.slice(5))
</script>
