<template>
  <el-dialog
    :model-value="visible"
    title="项目风险"
    width="min(620px, calc(100vw - 24px))"
    @update:model-value="emit('update:visible', $event)"
  >
    <p class="risk-context">{{ projectName }} · 规则分析<span v-if="report?.asOf"> · {{ report.asOf }}</span></p>
    <p class="risk-context">显示项目内的逾期、前置任务影响及容量风险，不会修改任务。</p>
    <div v-if="pending" role="status" class="risk-context">正在检查项目风险…</div>
    <el-alert v-else-if="error" :title="error" type="warning" :closable="false" show-icon />
    <el-empty v-else-if="report && !report.items.length" description="当前规则下未发现风险" :image-size="56" />
    <ul v-else-if="report" class="risk-list" aria-label="风险结果">
      <li v-for="(item, index) in report.items" :key="`${item.kind}-${item.taskId || ''}-${index}`" class="risk-row">
        <div class="risk-title">
          <el-tag :type="item.level === 'HIGH' ? 'danger' : 'warning'" size="small">
            {{ item.level === 'HIGH' ? '高风险' : '需关注' }}
          </el-tag>
          <strong>{{ item.memberName ? `${item.memberName} · ${item.title}` : item.title }}</strong>
        </div>
        <p>{{ item.detail }}</p>
        <el-button v-if="item.taskId" link type="primary" @click="viewTask(item.taskId)">查看任务</el-button>
      </li>
    </ul>
    <template #footer>
      <el-button :disabled="pending || !projectId" @click="load">重新检查</el-button>
      <el-button @click="emit('update:visible', false)">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { aiApi, aiErrorText, type ProjectRiskScan } from '@/api/ai'
import { useAuthStore } from '@/stores'
import { openDetail } from '@/composables/useTaskSelection'

const props = defineProps<{ visible: boolean; projectId: string; projectName: string }>()
const emit = defineEmits<{ 'update:visible': [visible: boolean] }>()
const auth = useAuthStore()
const pending = ref(false)
const error = ref('')
const report = ref<ProjectRiskScan>()
let active: AbortController | undefined

function reset() {
  active?.abort()
  active = undefined
  report.value = undefined
  error.value = ''
  pending.value = false
}

async function load() {
  const project = props.projectId
  const member = auth.memberId
  reset()
  if (!props.visible || !project || !member) return
  const controller = new AbortController()
  active = controller
  pending.value = true
  try {
    const { data } = await aiApi.projectRisk(project, controller.signal)
    if (active === controller && props.projectId === project && auth.memberId === member) {
      if (data?.projectId !== project || !Array.isArray(data.items)) throw new Error('Invalid report')
      report.value = data
    }
  } catch (err) {
    if (active === controller) error.value = aiErrorText(err, '风险检查暂不可用，请稍后重试。')
  } finally {
    if (active === controller) {
      active = undefined
      pending.value = false
    }
  }
}

async function viewTask(taskId: string) {
  const project = props.projectId
  const member = auth.memberId
  emit('update:visible', false)
  await nextTick()
  if (props.projectId === project && auth.memberId === member) openDetail(taskId, false, project)
}

watch(() => props.visible, (visible) => { if (visible) void load(); else reset() })
watch(() => [props.projectId, auth.memberId, auth.isLoggedIn], () => {
  reset()
  if (props.visible) emit('update:visible', false)
}, { flush: 'sync' })
onBeforeUnmount(reset)
</script>

<style scoped>
.risk-context { color: var(--text-secondary); margin: 0 0 10px; }
.risk-list { list-style: none; display: grid; gap: 8px; max-height: 55dvh; overflow: auto; }
.risk-row { padding: 12px; border: 1px solid var(--border); border-radius: 8px; overflow-wrap: anywhere; }
.risk-title { display: flex; align-items: flex-start; gap: 8px; }
.risk-row p { color: var(--text-secondary); margin: 7px 0 4px; }
</style>
