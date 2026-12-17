<template>
  <div class="ai-body">
    <div class="ai-welcome">
      <div class="ai-welcome-mark" aria-hidden="true">
        <HubIcon name="magic" :size="22" />
      </div>
      <h2>今天想推进什么？</h2>
      <p>{{ store.welcomeText }}</p>
      <template v-if="list.length">
        <div class="ai-suggest-label">
          试试这样开始
        </div>
        <div class="ai-suggest-grid">
          <button
            v-for="item in list"
            :key="item.key"
            type="button"
            class="ai-suggest"
            :disabled="!store.projectId"
            @click="store.runSuggestion(item)"
          >
            {{ item.label }}<small>{{ item.sub }}</small>
          </button>
        </div>
      </template>
      <AiMenu
        v-if="!store.projectId"
        class="ai-pick-project"
        :model-value="store.projectId"
        :items="store.projectItems"
        @update:model-value="store.switchProject"
      >
        <template #trigger="{ toggle, open }">
          <button
            type="button"
            class="ai-card-btn"
            aria-haspopup="menu"
            :aria-expanded="open"
            @click="toggle"
          >
            <HubIcon name="folder" :size="14" />选择项目
          </button>
        </template>
      </AiMenu>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { useAiAssistantStore } from '@/stores/aiAssistant'
import AiMenu from './AiMenu.vue'

const store = useAiAssistantStore()
const route = useRoute()
const list = computed(() => store.suggestions(String(route.name || '')))
</script>
