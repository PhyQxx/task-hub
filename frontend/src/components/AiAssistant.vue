<template>
  <Transition name="ai-fab">
    <button
      v-show="store.available && !store.open"
      ref="fab"
      type="button"
      class="ai-fab"
      :aria-label="fabLabel"
      :title="fabLabel"
      @click="store.openPanel()"
    >
      <HubIcon name="magic" :size="23" />
      <i v-if="store.pendingCount" class="fab-badge" aria-hidden="true" />
    </button>
  </Transition>
  <Transition name="ai-panel">
    <section
      v-if="store.open"
      class="ai-panel"
      role="dialog"
      aria-labelledby="ai-assistant-title"
      @keydown.tab="trapTab"
    >
      <AiAssistantHeader />
      <AiTaskUpdatePanel v-if="store.taskUpdateOpen" :key="store.taskUpdateScope" />
      <AiWeeklyReportPanel v-else-if="store.weeklyReportOpen" :key="store.weeklyReportScope" />
      <AiDelayImpactPanel v-else-if="store.delayImpactOpen" :key="store.delayImpactScope" />
      <template v-else>
        <AiMessageList v-if="store.hasConversation" />
        <AiWelcome v-else />
        <AiComposer />
        <AiCapabilityCatalog v-if="store.catalogOpen" />
      </template>
    </section>
  </Transition>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useAiAssistantStore } from '@/stores/aiAssistant'
import AiAssistantHeader from './ai-assistant/AiAssistantHeader.vue'
import AiMessageList from './ai-assistant/AiMessageList.vue'
import AiWelcome from './ai-assistant/AiWelcome.vue'
import AiComposer from './ai-assistant/AiComposer.vue'
import AiCapabilityCatalog from './ai-assistant/AiCapabilityCatalog.vue'
import AiTaskUpdatePanel from './ai-assistant/AiTaskUpdatePanel.vue'
import AiWeeklyReportPanel from './ai-assistant/AiWeeklyReportPanel.vue'
import AiDelayImpactPanel from './ai-assistant/AiDelayImpactPanel.vue'

const store = useAiAssistantStore()
const fab = ref<HTMLButtonElement>()
const fabLabel = computed(() => (store.pendingCount ? `AI 助手，${store.pendingCount} 项待确认` : 'AI 助手'))

// 关闭后把焦点还回悬浮钮；面板里的输入框由 AiComposer 在挂载时聚焦。
watch(
  () => store.open,
  async (isOpen) => {
    if (isOpen) return
    await nextTick()
    if (!store.open) fab.value?.focus({ preventScroll: true })
  },
)

function trapTab(e: KeyboardEvent) {
  const panel = e.currentTarget as HTMLElement
  const nodes = Array.from(panel.querySelectorAll<HTMLElement>('button,input,textarea,select,[tabindex="0"]')).filter(
    (el) => !el.matches(':disabled') && el.tabIndex >= 0 && el.offsetParent !== null,
  )
  const first = nodes[0]
  const last = nodes[nodes.length - 1]
  if (!first) return
  const current = document.activeElement
  if (!panel.contains(current)) {
    e.preventDefault()
    first.focus()
  } else if (e.shiftKey && current === first) {
    e.preventDefault()
    last.focus()
  } else if (!e.shiftKey && current === last) {
    e.preventDefault()
    first.focus()
  }
}

// 命令面板、任务详情遮罩、Element 弹层打开时，ESC 归它们处理。
function overlaysOpen() {
  return !!document.querySelector(
    '.el-overlay:not([style*="display: none"]),.el-popper:not([style*="display: none"]),.cmd-overlay,.ctx-menu,.notification-panel,.inspector-shell.overlay',
  )
}
function onKeydown(e: KeyboardEvent) {
  if (e.key !== 'Escape' || e.isComposing || !store.open || e.defaultPrevented) return
  if (document.querySelector('.ai-menu') || overlaysOpen()) return
  e.preventDefault()
  if (store.catalogOpen) {
    store.toggleCatalog(false)
    void nextTick(() => document.querySelector<HTMLElement>('[data-ai-catalog]')?.focus())
    return
  }
  store.closePanel()
}

onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))
</script>
