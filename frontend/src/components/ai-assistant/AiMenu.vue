<template>
  <div ref="root" class="ai-menu-wrap" @focusout="onFocusout">
    <slot name="trigger" :toggle="toggle" :open="visible" />
    <div
      v-if="visible"
      ref="menu"
      class="ai-menu"
      :class="direction"
      role="menu"
      @keydown="onKeydown"
    >
      <button
        v-for="item in items"
        :key="item.id"
        type="button"
        role="menuitemradio"
        :aria-checked="item.id === modelValue"
        :disabled="item.disabled"
        tabindex="-1"
        @click="pick(item.id)"
      >
        <HubIcon v-if="item.icon" :name="item.icon" :size="14" />
        <span>{{ item.label }}</span>
        <HubIcon name="check" :size="14" class="ai-menu-check" />
      </button>
    </div>
  </div>
</template>

<script setup lang="ts" generic="T extends string">
import { nextTick, onBeforeUnmount, ref } from 'vue'

export interface AiMenuItem<T extends string = string> {
  id: T
  label: string
  icon?: string
  disabled?: boolean
}

const props = withDefaults(defineProps<{ modelValue: T; items: AiMenuItem<T>[]; direction?: 'up' | 'down' }>(), {
  direction: 'down',
})
const emit = defineEmits<{ 'update:modelValue': [id: T] }>()

const root = ref<HTMLElement>()
const menu = ref<HTMLElement>()
const visible = ref(false)

async function focusChecked() {
  await nextTick()
  const nodes = menu.value?.querySelectorAll<HTMLButtonElement>('button:not(:disabled)')
  const current = props.items.findIndex((item) => item.id === props.modelValue)
  nodes?.[Math.max(0, current)]?.focus()
}
async function open() {
  visible.value = true
  await focusChecked()
  document.addEventListener('keydown', onDocumentKeydown)
  document.addEventListener('pointerdown', onOutside)
}
function close(restoreFocus = false) {
  if (!visible.value) return
  visible.value = false
  document.removeEventListener('keydown', onDocumentKeydown)
  document.removeEventListener('pointerdown', onOutside)
  if (restoreFocus) trigger()?.focus()
}
function toggle() {
  if (visible.value) close(true)
  else void open()
}
function trigger(): HTMLElement | null {
  return root.value?.querySelector<HTMLElement>('[aria-haspopup="menu"]') || null
}
function pick(id: T) {
  emit('update:modelValue', id)
  close(true)
}
function onOutside(e: Event) {
  if (e.target instanceof Node && root.value && !root.value.contains(e.target)) close()
}
function onDocumentKeydown(e: KeyboardEvent) {
  if (!visible.value) return
  if (e.key === 'Escape') {
    e.preventDefault()
    e.stopPropagation()
    close(true)
  }
}
function onFocusout(e: FocusEvent) {
  if (e.relatedTarget instanceof Node && root.value && !root.value.contains(e.relatedTarget)) close()
}
function onKeydown(e: KeyboardEvent) {
  const nodes = Array.from(menu.value?.querySelectorAll<HTMLButtonElement>('button:not(:disabled)') || [])
  if (!nodes.length) return
  const index = nodes.indexOf(document.activeElement as HTMLButtonElement)
  const move = (next: number) => {
    e.preventDefault()
    nodes[(next + nodes.length) % nodes.length].focus()
  }
  if (e.key === 'ArrowDown') move(index + 1)
  else if (e.key === 'ArrowUp') move(index - 1)
  else if (e.key === 'Home') move(0)
  else if (e.key === 'End') move(nodes.length - 1)
  else if (e.key === 'Tab') close()
}

onBeforeUnmount(() => close())
</script>
