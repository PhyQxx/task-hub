<template>
  <Transition name="fade">
    <div v-if="visible" class="cmd-overlay" @click.self="close()">
      <div class="cmd-dialog" role="dialog" aria-label="命令面板" aria-modal="true" @keydown.tab.prevent="cycleFocus">
        <div class="cmd-search-wrap">
          <span class="cmd-icon"><HubIcon name="search" /></span>
          <input
            ref="inputRef"
            v-model="query"
            role="combobox"
            aria-label="搜索命令与任务"
            aria-expanded="true"
            aria-controls="command-results"
            :aria-activedescendant="totalItems ? 'command-' + selectedIndex : undefined"
            class="cmd-input"
            placeholder="搜索任务、导航或执行操作..."
            @keydown.down.prevent="moveDown"
            @keydown.up.prevent="moveUp"
            @keydown.enter.prevent="!$event.isComposing && executeAction()"
          >
          <button ref="closeButton" type="button" class="cmd-esc" @click="close()">
            关闭
          </button>
        </div>

        <div id="command-results" ref="resultsRef" role="listbox" class="cmd-results">
          <div v-for="(group, gIdx) in groups" :key="group.title" class="cmd-group">
            <div v-if="group.items.length" class="cmd-group-title">
              {{ group.title }}
            </div>
            <div
              v-for="(item, iIdx) in group.items"
              :id="'command-' + absoluteIndex(gIdx, iIdx)"
              :key="item.id"
              role="option"
              :aria-selected="isSelected(gIdx, iIdx)"
              class="cmd-item"
              :class="{ active: isSelected(gIdx, iIdx) }"
              @mouseenter="selectedIndex = absoluteIndex(gIdx, iIdx)"
              @click="executeAction(absoluteIndex(gIdx, iIdx))"
            >
              <span class="item-icon"><HubIcon :name="item.icon" /></span>
              <span class="item-label">{{ item.label }}</span>
              <span v-if="item.shortcut" class="item-shortcut">{{ item.shortcut }}</span>
            </div>
          </div>

          <div v-if="!totalItems" class="cmd-no-results">
            未找到相关结果
          </div>
        </div>

        <div class="cmd-footer">
          <div class="footer-tip">
            <span>↑↓</span> 选择
          </div>
          <div class="footer-tip">
            <span>ENTER</span> 执行
          </div>
          <div class="footer-tip">
            <span>ESC</span> 关闭
          </div>
        </div>
      </div>
    </div>
  </Transition>
</template>

<script setup lang="ts">
import { ref, computed, onMounted, onBeforeUnmount, watch, nextTick } from 'vue'
import { pages } from '@/navigation'
import { useRouter } from 'vue-router'
import { useTaskStore, useUIStore } from '@/stores'

const emit = defineEmits<{ refresh: []; 'open-ai': [feature: 'decompose' | 'copilot', prompt: string] }>()
const router = useRouter()
const taskStore = useTaskStore()
const uiStore = useUIStore()

const visible = ref(false)
const query = ref('')
const selectedIndex = ref(0)
const inputRef = ref<HTMLInputElement>()
const closeButton = ref<HTMLButtonElement>()
function cycleFocus() {
  if (document.activeElement === inputRef.value) closeButton.value?.focus()
  else inputRef.value?.focus()
}
const resultsRef = ref<HTMLElement>()

const navigationItems = [{ path: '/', label: '首页概览', icon: 'logo' }, ...pages.slice(0, 6)].map((p) => ({
  ...p,
  id: p.path,
  shortcut: '',
  action: () => {
    // 跳转后把焦点移到新页面的标题，而不是留在旧页面元素或 body 上。
    router.push(p.path).then(() => requestAnimationFrame(() => {
      document.getElementById('page-title')?.focus({ preventScroll: true })
    }))
  },
}))
let previous: HTMLElement | null
function open() {
  previous = document.activeElement as HTMLElement
  visible.value = true
}
defineExpose({ open })
watch(query, () => (selectedIndex.value = 0))
watch(selectedIndex, () =>
  nextTick(() => resultsRef.value?.querySelector('.active')?.scrollIntoView({ block: 'nearest' })),
)

const props = defineProps<{ readonly: boolean; canDecompose?: boolean; canAskProject?: boolean }>()
const aiPrefix = computed(() => query.value.match(/^(?:@ai|\/ai)(?:\s+(.*))?$/i))
const aiActions = computed(() => [
  ...(props.canDecompose ? [{ id: 'act-ai-decompose', label: '自然语言建单', icon: 'magic', shortcut: '', action: () => emit('open-ai', 'decompose', aiPrefix.value?.[1] || '') }] : []),
  ...(props.canAskProject ? [{ id: 'act-ai-copilot', label: '项目助手', icon: 'magic', shortcut: '', action: () => emit('open-ai', 'copilot', aiPrefix.value?.[1] || '') }] : []),
])
const actionItems = computed(() =>
  [
    {
      id: 'act-new-task',
      label: '新建任务',
      icon: 'add',
      shortcut: 'N',
      action: () => {
        window.dispatchEvent(new CustomEvent('cmd-new-task'))
      },
    },
    {
      id: 'act-theme',
      label: `切换外观`,
      icon: 'auto',
      shortcut: 'T',
      action: () => {
        uiStore.toggleTheme()
      },
    },
    {
      id: 'act-refresh',
      label: '刷新当前数据',
      icon: 'refresh',
      shortcut: 'R',
      action: () => {
        emit('refresh')
      },
    },
  ].filter((i) => !props.readonly || i.id !== 'act-new-task'),
)

const taskItems = computed(() => {
  if (!query.value) return []
  return taskStore.tasks
    .filter((t) => t.title.toLowerCase().includes(query.value.toLowerCase()))
    .slice(0, 8)
    .map((t) => ({
      shortcut: '',
      id: `task-${t.id}`,
      label: t.title,
      icon: 'logo',
      action: () => {
        window.dispatchEvent(new CustomEvent('cmd-open-task', { detail: { taskId: String(t.taskId || t.id) } }))
      },
    }))
})

const groups = computed(() =>
  [
    { title: 'AI 助手', items: aiActions.value.filter((item) => aiPrefix.value || item.label.includes(query.value)) },
    { title: '常用操作', items: aiPrefix.value ? [] : actionItems.value.filter((i) => i.label.includes(query.value)) },
    { title: '视图导航', items: navigationItems.filter((i) => i.label.includes(query.value)) },
    { title: '匹配任务', items: taskItems.value },
  ].filter((g) => g.items.length > 0),
)

const totalItems = computed(() => groups.value.reduce((acc, g) => acc + g.items.length, 0))

function absoluteIndex(gIdx: number, iIdx: number) {
  let count = 0
  for (let i = 0; i < gIdx; i++) count += groups.value[i].items.length
  return count + iIdx
}

function isSelected(gIdx: number, iIdx: number) {
  return selectedIndex.value === absoluteIndex(gIdx, iIdx)
}

function moveDown() {
  selectedIndex.value = (selectedIndex.value + 1) % (totalItems.value || 1)
}

function moveUp() {
  selectedIndex.value = (selectedIndex.value - 1 + totalItems.value) % (totalItems.value || 1)
}

function executeAction(index = selectedIndex.value) {
  let count = 0
  for (const group of groups.value) {
    for (const item of group.items) {
      if (count === index) {
        if (item.id.startsWith('act-ai-')) {
          item.action()
          close(false)
        } else {
          close(false)
          item.action()
        }
        return
      }
      count++
    }
  }
}

function close(restoreFocus = true) {
  const target = previous
  previous = null
  // 仅取消关闭（Esc / 点击遮罩 / 关闭按钮 / ⌘K 收起）时还焦到原元素；
  // 执行命令或导航后关闭不再同步把焦点还给旧按钮，避免闪焦或触发旧按钮点击。
  if (visible.value && restoreFocus) target?.focus({ preventScroll: true })
  visible.value = false
  query.value = ''
  selectedIndex.value = 0
}

function handleKeydown(e: KeyboardEvent) {
  if (e.isComposing || document.querySelector('.inspector-shell.overlay,.el-overlay:not([style*="display: none"])'))
    return
  if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault()
    if (visible.value) close()
    else open()
    return
  }

  if (visible.value && e.key === 'Escape') {
    e.preventDefault()
    close()
    return
  }

  if (visible.value && !query.value && !e.ctrlKey && !e.metaKey && !e.altKey) {
    const key = e.key.toLowerCase()
    if (key === 'n' && !props.readonly) {
      e.preventDefault()
      close(false)
      window.dispatchEvent(new CustomEvent('cmd-new-task'))
    } else if (key === 't') {
      e.preventDefault()
      close(false)
      uiStore.toggleTheme()
    } else if (key === 'r') {
      e.preventDefault()
      close(false)
      emit('refresh')
    }
  }
}

watch(visible, (v) => {
  if (v) {
    nextTick(() => {
      if (visible.value) inputRef.value?.focus()
    })
  }
})

onMounted(() => {
  window.addEventListener('keydown', handleKeydown)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', handleKeydown)
})
</script>

<style scoped>
.cmd-overlay {
  position: fixed;
  inset: 0;
  background: #0005;
  z-index: 2000;
  display: flex;
  justify-content: center;
  padding-top: 15vh;
}

.cmd-dialog {
  width: 640px;
  max-width: 90vw;
  background: var(--surface-1);
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  height: fit-content;
  max-height: 60vh;
}

.cmd-search-wrap {
  display: flex;
  align-items: center;
  padding: 16px 20px;
  border-bottom: 1px solid var(--border);
  gap: 12px;
}

.cmd-icon {
  font-size: 18px;
  opacity: 0.5;
}

.cmd-input {
  flex: 1;
  background: transparent;
  border: none;
  color: var(--text);
  font-size: 16px;
  outline: none;
}

.cmd-input::placeholder {
  color: var(--text-secondary);
  opacity: 1;
}

.cmd-esc {
  font-size: 12px;
  min-height: 30px;
  font-weight: 800;
  color: var(--text-faint);
  background: var(--surface-3);
  padding: 2px 6px;
  border-radius: 4px;
}

.cmd-results {
  overflow-y: auto;
  padding: 8px;
}

.cmd-group-title {
  font-size: 12px;
  font-weight: 700;
  color: var(--text-faint);
  padding: 12px 12px 6px;
  text-transform: uppercase;
  letter-spacing: 0.5px;
}

.cmd-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: all 0.1s;
}

.cmd-item.active {
  background: var(--primary-bg);
  color: var(--primary);
}

.item-icon {
  font-size: 16px;
}
.item-label {
  min-width: 0;
  overflow-wrap: anywhere;
  flex: 1;
  font-size: 14px;
  font-weight: 500;
}
.item-shortcut {
  font-size: 12px;
  color: var(--text-secondary);
}
.cmd-item.active .item-shortcut {
  color: var(--primary);
}

.cmd-no-results {
  padding: 40px;
  text-align: center;
  color: var(--text-faint);
  font-size: 14px;
}

.cmd-footer {
  background: var(--surface-2);
  padding: 10px 20px;
  border-top: 1px solid var(--border-subtle);
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
}

.footer-tip {
  font-size: 12px;
  color: var(--text-faint);
  display: flex;
  align-items: center;
  gap: 4px;
}

.footer-tip span {
  background: var(--surface-4);
  padding: 1px 4px;
  border-radius: 3px;
  color: var(--text-secondary);
  font-weight: 700;
}

/* Transitions */
.fade-enter-active,
.fade-leave-active {
  transition:
    opacity 0.2s,
    transform 0.2s;
}
.fade-enter-from,
.fade-leave-to {
  opacity: 0;
  transform: scale(0.98);
}
</style>
