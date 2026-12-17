<template>
  <div ref="body" class="ai-body" role="log" aria-live="polite" aria-label="对话记录">
    <div v-if="!store.projectId" class="ai-notice">
      <HubIcon name="info" :size="14" />
      <span>当前是「全部项目」。请选择一个项目，助手才能读取它的任务。</span>
    </div>
    <AiMessage v-for="message in store.currentChat.messages" :key="message.id" :message="message" />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useAiAssistantStore } from '@/stores/aiAssistant'
import AiMessage from './AiMessage.vue'

const store = useAiAssistantStore()
const body = ref<HTMLElement>()
const messages = computed(() => store.currentChat.messages)

// 用户还停在底部附近时才跟随滚动；往上翻看历史时不打断。
function stick() {
  const el = body.value
  if (!el) return
  const nearBottom = el.scrollHeight - el.scrollTop - el.clientHeight < 80
  if (!nearBottom && messages.value.length > 1) return
  requestAnimationFrame(() => {
    if (body.value) body.value.scrollTop = body.value.scrollHeight
  })
}

watch(
  () => [messages.value.length, messages.value.at(-1)?.text, messages.value.at(-1)?.card] as const,
  stick,
)
onMounted(stick)
</script>
