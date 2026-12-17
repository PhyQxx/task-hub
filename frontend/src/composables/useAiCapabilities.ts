import { shallowRef, watch } from 'vue'
import { aiApi, type AiCapabilities } from '@/api/ai'
import { useAuthStore } from '@/stores'

const disabled: AiCapabilities = {
  workLogDraft: false,
  projectRisk: false,
  decompose: false,
  schedule: false,
  copilot: false,
  taskUpdate: false,
  weeklyReport: false,
  delayImpact: false,
  delayCompare: false,
  delayMitigation: false,
}

export function useAiCapabilities() {
  const auth = useAuthStore()
  const capabilities = shallowRef(disabled)
  watch(
    () => [auth.isLoggedIn, auth.memberId] as const,
    ([loggedIn, memberId], _previous, onCleanup) => {
      capabilities.value = disabled
      if (!loggedIn || !memberId) return
      const controller = new AbortController()
      onCleanup(() => controller.abort())
      void aiApi
        .capabilities(controller.signal)
        .then(({ data }) => {
          if (!controller.signal.aborted) {
            capabilities.value = {
              workLogDraft: data?.workLogDraft === true,
              projectRisk: data?.projectRisk === true,
              decompose: data?.decompose === true,
              schedule: data?.schedule === true,
              copilot: data?.copilot === true,
              taskUpdate: data?.taskUpdate === true,
              weeklyReport: data?.weeklyReport === true,
              delayImpact: data?.delayImpact === true,
              delayCompare: data?.delayCompare === true,
              delayMitigation: data?.delayMitigation === true,
            }
          }
        })
        .catch(() => {
          // Older hubs and unavailable AI endpoints leave normal tools unaffected.
        })
    },
    { immediate: true, flush: 'sync' },
  )
  return capabilities
}
