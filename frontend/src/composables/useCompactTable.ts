import { onBeforeUnmount, ref } from 'vue'

// 只渲染一种布局，避免详情返回和方向键找到隐藏的任务按钮。
export function useCompactTable() {
  const media = window.matchMedia('(width < 520px)')
  const compact = ref(media.matches)
  const sync = () => (compact.value = media.matches)
  media.addEventListener('change', sync)
  onBeforeUnmount(() => media.removeEventListener('change', sync))
  return compact
}
