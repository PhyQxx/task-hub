<template>
  <footer class="ai-composer">
    <div class="ai-input-wrap">
      <textarea
        ref="input"
        class="ai-input"
        rows="1"
        :value="chat.text"
        :placeholder="placeholder"
        :maxlength="chat.mode === 'qa' ? 500 : 3000"
        aria-label="给 AI 助手的消息"
        @input="onInput"
        @keydown="onKeydown"
      />
      <button
        type="button"
        class="ai-send"
        :class="{ stop: store.busy }"
        :disabled="!store.busy && !canSend"
        :aria-label="store.busy ? '停止生成' : '发送'"
        @click="store.busy ? store.stop() : store.send()"
      >
        <template v-if="store.busy">
          <HubIcon name="stop" :size="14" />停止
        </template>
        <template v-else>
          发送
        </template>
      </button>
    </div>
    <div class="ai-composer-row">
      <AiMenu :model-value="chat.mode" :items="MODES" direction="up" @update:model-value="store.setMode">
        <template #trigger="{ toggle, open }">
          <button
            type="button"
            class="ai-pill"
            :class="{ accent }"
            aria-haspopup="menu"
            :aria-expanded="open"
            aria-label="处理方式"
            @click="toggle"
          >
            <span>{{ modeLabel }}</span>
            <HubIcon name="down" :size="14" />
          </button>
        </template>
      </AiMenu>
      <span class="ai-hint">Enter 发送 · Shift+Enter 换行</span>
    </div>
  </footer>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { detectIntent, type AiIntent } from '@/composables/useAiAssistantChat'
import { useAiAssistantStore, type AiMode } from '@/stores/aiAssistant'
import AiMenu, { type AiMenuItem } from './AiMenu.vue'

const store = useAiAssistantStore()
const MODES: AiMenuItem<AiMode>[] = [
  { id: 'auto', label: '自动识别' },
  { id: 'qa', label: '项目问答' },
  { id: 'draft', label: '自然语言建单' },
]
const INTENT_LABEL: Record<AiIntent, string> = {
  draft: '将按「建单」处理',
  risk: '将查「项目风险」',
  estimate: '将查「工时参考」',
  worklog: '将生成「日志草稿」',
  schedule: '将做「智能排程」',
  qa: '自动识别',
}

const input = ref<HTMLTextAreaElement>()
const chat = computed(() => store.currentChat)
const hasText = computed(() => !!chat.value.text.trim())
// 自动识别只高亮模式标签，发送前始终能看到将按哪种能力处理。
const detected = computed<AiIntent>(() => detectIntent(chat.value.text))
const accent = computed(() => chat.value.mode === 'draft' || (chat.value.mode === 'auto' && hasText.value && detected.value === 'draft'))
const modeLabel = computed(() => {
  if (chat.value.mode === 'draft') return '自然语言建单'
  if (chat.value.mode === 'qa') return '项目问答'
  return hasText.value ? INTENT_LABEL[detected.value] : '自动识别'
})
const canSend = computed(() => hasText.value && !!store.projectId)
const placeholder = computed(() =>
  chat.value.mode === 'draft'
    ? '描述要做的事，多项任务可分行列出…'
    : chat.value.mode === 'qa'
      ? '问问项目情况，例如：有哪些逾期的任务？'
      : '问问项目情况，或描述要创建的任务…',
)

function resize() {
  const el = input.value
  if (!el) return
  el.style.height = 'auto'
  el.style.height = Math.min(el.scrollHeight, 118) + 'px'
}
function onInput(e: Event) {
  store.setText((e.target as HTMLTextAreaElement).value)
}
function onKeydown(e: KeyboardEvent) {
  if (e.key !== 'Enter' || e.shiftKey || e.isComposing || e.keyCode === 229) return
  e.preventDefault()
  if (!store.busy) store.send()
}

// 等 DOM 里的值更新后再量高度，否则发送后输入框会停留在多行的高度
watch(() => chat.value.text, resize, { flush: 'post' })
onMounted(() => {
  resize()
  input.value?.focus()
})
</script>
