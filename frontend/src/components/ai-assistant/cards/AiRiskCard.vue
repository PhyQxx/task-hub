<template>
  <section class="ai-card" aria-label="项目风险">
    <header class="ai-card-head">
      <HubIcon name="info" :size="17" />
      <strong>项目风险{{ items.length ? ` · ${items.length} 项` : '' }}</strong>
      <span class="ai-tag read">只读</span>
    </header>
    <p v-if="!items.length" class="ai-card-note ai-card-note-padded">
      当前没有发现逾期、前置延误或容量风险。
    </p>
    <ul v-else class="ai-risk-list ai-card-body">
      <li v-for="(item, index) in items" :key="`${item.kind}-${item.taskId || ''}-${index}`">
        <i class="ai-lv" :class="item.level" aria-hidden="true" />
        <div>
          <div class="ai-risk-title">
            <strong>
              <span class="sr-only">{{ item.level === 'HIGH' ? '高风险：' : '需关注：' }}</span>
              {{ item.memberName ? `${item.memberName} · ${item.title}` : item.title }}
            </strong>
            <button
              v-if="item.taskId"
              type="button"
              class="ai-card-btn quiet"
              @click="emit('open-task', item.taskId)"
            >
              查看任务 ›
            </button>
          </div>
          <p>{{ item.detail }}</p>
        </div>
      </li>
    </ul>
  </section>
</template>

<script setup lang="ts">
import type { ProjectRiskItem } from '@/api/ai'

defineProps<{ items: ProjectRiskItem[] }>()
const emit = defineEmits<{ 'open-task': [taskId: string] }>()
</script>
