<template>
  <header class="ai-header">
    <div class="ai-avatar" aria-hidden="true">
      <HubIcon name="magic" :size="22" />
    </div>
    <div class="ai-headings">
      <strong id="ai-assistant-title">AI 助手</strong>
      <AiMenu
        v-if="!store.busy"
        :model-value="store.projectId"
        :items="store.projectItems"
        @update:model-value="store.switchProject"
      >
        <template #trigger="{ toggle, open }">
          <button
            type="button"
            class="ai-project"
            aria-haspopup="menu"
            :aria-expanded="open"
            :aria-label="store.projectId ? '切换助手使用的项目' : '选择一个项目'"
            :title="store.projectId ? '切换助手使用的项目' : '选择一个项目'"
            @click="toggle"
          >
            <HubIcon name="folder" :size="14" />
            <span>{{ projectName }}</span>
            <HubIcon name="down" :size="14" />
          </button>
        </template>
      </AiMenu>
      <div v-else class="ai-status" role="status">
        {{ store.status }}
      </div>
    </div>
    <div class="ai-head-actions" :class="{ 'ai-head-actions-wrap': store.canDelayImpact }">
      <button
        v-if="store.canDelayImpact"
        type="button"
        class="ai-pill"
        :class="{ accent: store.delayImpactOpen }"
        :aria-pressed="store.delayImpactOpen"
        :disabled="store.busy || store.taskUpdateLocked"
        @click="store.delayImpactOpen ? store.closeDelayImpact() : store.openDelayImpact()"
      >
        延期推演
      </button>
      <button
        v-if="store.canWeeklyReport"
        type="button"
        class="ai-pill"
        :class="{ accent: store.weeklyReportOpen }"
        :aria-pressed="store.weeklyReportOpen"
        :disabled="store.busy || store.taskUpdateLocked"
        @click="store.weeklyReportOpen ? store.closeWeeklyReport() : store.openWeeklyReport()"
      >
        项目周报
      </button>
      <button
        v-if="store.canTaskUpdate"
        type="button"
        class="ai-pill"
        :class="{ accent: store.taskUpdateOpen }"
        :aria-pressed="store.taskUpdateOpen"
        :disabled="store.busy || store.taskUpdateLocked"
        @click="store.taskUpdateOpen ? store.closeTaskUpdate() : store.openTaskUpdate()"
      >
        更新任务
      </button>
      <button
        type="button"
        class="ai-pill"
        v-if="!store.taskUpdateOpen && !store.weeklyReportOpen && !store.delayImpactOpen"
        data-ai-catalog
        :aria-expanded="store.catalogOpen"
        @click="store.toggleCatalog()"
      >
        能力目录
      </button>
      <button
        type="button"
        class="icon-btn"
        v-if="!store.taskUpdateOpen && !store.weeklyReportOpen && !store.delayImpactOpen"
        aria-label="新对话"
        title="新对话"
        :disabled="store.busy || !store.hasConversation"
        @click="store.newConversation()"
      >
        <HubIcon name="add" />
      </button>
      <button
        type="button"
        class="icon-btn"
        aria-label="关闭 AI 助手"
        title="关闭"
        :disabled="store.taskUpdateLocked"
        @click="store.closePanel()"
      >
        <HubIcon name="close" />
      </button>
    </div>
  </header>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useProjectStore } from '@/stores'
import { useAiAssistantStore } from '@/stores/aiAssistant'
import AiMenu from './AiMenu.vue'

const store = useAiAssistantStore()
const projects = useProjectStore()
const projectName = computed(() =>
  store.projectId ? projects.currentProject?.name || '当前项目' : '全部项目 · 未选择',
)
</script>

<style scoped>
.ai-head-actions-wrap {
  flex: 0 1 auto;
  flex-wrap: wrap;
  justify-content: flex-end;
}
</style>
