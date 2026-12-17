import { ref, watch } from 'vue'
import { useProjectStore } from '@/stores'

export const following = ref(false)
export const selected = ref('')
export function openDetail(id: string, manual = false, noticeProjectId?: string) {
  window.dispatchEvent(new CustomEvent('cmd-open-task', { detail: { taskId: String(id), manual, noticeProjectId } }))
}

// 焦点和批量勾选分离，方向键只在任务主体间移动
export function moveFocus(e: KeyboardEvent) {
  if (e.isComposing || !(e.target instanceof HTMLElement) || !e.target.matches('[data-task]')) return
  if (!['ArrowUp', 'ArrowDown'].includes(e.key)) return
  e.preventDefault()
  const rows = Array.from(document.querySelectorAll<HTMLElement>('.main [data-task]'))
  const row = rows[rows.indexOf(e.target) + (e.key === 'ArrowUp' ? -1 : 1)]
  if (row) {
    row.focus()
    if (document.querySelector('.inspector-shell:not(.overlay)')) {
      following.value = true
      row.click()
      requestAnimationFrame(() => (following.value = false))
    }
  }
}
export function resetSelection() {
  const projects = useProjectStore()
  watch(
    () => projects.currentProjectId,
    () => {
      selected.value = ''
    },
  )
}
