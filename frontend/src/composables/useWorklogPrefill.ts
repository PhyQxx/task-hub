import { onMounted, ref, watch } from 'vue'

export interface WorklogPrefill {
  logDate: string
  todayProgress: string
  tomorrowPlan: string
  blockers: string
}

// 助手生成的日志草稿先放在这里，等工作日志页挂载后取走；页面已打开时由 watch 立即处理。
const pending = ref<WorklogPrefill>()

export function requestWorklogPrefill(prefill: WorklogPrefill) {
  pending.value = prefill
}

export function clearWorklogPrefill() {
  pending.value = undefined
}

/** 工作日志页调用：有待填入的草稿时执行 apply（只填空白字段），随后清空。 */
export function useWorklogPrefill(apply: (prefill: WorklogPrefill) => void | Promise<void>) {
  const run = () => {
    const prefill = pending.value
    if (!prefill) return
    pending.value = undefined
    void apply(prefill)
  }
  onMounted(run)
  watch(pending, run)
}
