<template>
  <div class="ai-sheet" role="dialog" aria-label="AI 能力目录">
    <header>
      <HubIcon name="magic" :size="17" />
      <strong>AI 能力目录</strong>
      <button ref="back" type="button" class="ai-card-btn" @click="store.toggleCatalog(false)">
        <HubIcon name="back" :size="14" />返回
      </button>
    </header>
    <div class="ai-sheet-body">
      <p>按当前项目和你的权限显示。只读能力直接给结果，写入能力都会先出预览。</p>
      <article v-for="item in list" :key="item.key" class="ai-cap" :class="{ off: !item.allowed }">
        <span class="ai-cap-icon" aria-hidden="true"><HubIcon :name="item.icon" :size="17" /></span>
        <div>
          <strong>{{ item.name }}</strong>
          <p>{{ item.desc }}</p>
        </div>
        <div class="ai-cap-side">
          <span class="ai-tag" :class="item.write && item.usable ? 'confirm' : 'read'">{{ item.state }}</span>
          <button v-if="item.allowed" type="button" class="ai-card-btn quiet" @click="store.tryCapability(item.key)">
            {{ item.key === 'schedule' ? '去甘特图' : '试试' }}
          </button>
        </div>
      </article>
      <article v-if="store.taskUpdateEnabled" class="ai-cap" :class="{ off: !store.canTaskUpdate }">
        <span class="ai-cap-icon" aria-hidden="true"><HubIcon name="magic" :size="17" /></span>
        <div>
          <strong>更新任务</strong>
          <p>用一句话更新已有任务的进度、状态或阻塞说明。只在本地解析，确认后才保存。</p>
        </div>
        <div class="ai-cap-side">
          <span class="ai-tag" :class="store.canTaskUpdate ? 'confirm' : 'read'">{{
            store.canTaskUpdate ? '写入需确认' : store.projectId ? '需编辑权限' : '选择项目后可用'
          }}</span>
          <button v-if="store.canTaskUpdate" type="button" class="ai-card-btn quiet" @click="store.openTaskUpdate()">
            试试
          </button>
        </div>
      </article>
      <article v-if="store.weeklyReportEnabled" class="ai-cap" :class="{ off: !store.canWeeklyReport }">
        <span class="ai-cap-icon" aria-hidden="true"><HubIcon name="magic" :size="17" /></span>
        <div>
          <strong>项目周报</strong>
          <p>汇总交付、逾期、阻塞和下周计划。结果仅供预览与复制，不会修改任务或发送消息。</p>
        </div>
        <div class="ai-cap-side">
          <span class="ai-tag read">{{ store.canWeeklyReport ? '只读' : store.projectId ? '需项目权限' : '选择项目后可用' }}</span>
          <button v-if="store.canWeeklyReport" type="button" class="ai-card-btn quiet" @click="store.openWeeklyReport()">
            试试
          </button>
        </div>
      </article>
      <article v-if="store.delayImpactEnabled" class="ai-cap" :class="{ off: !store.canDelayImpact }">
        <span class="ai-cap-icon" aria-hidden="true"><HubIcon name="magic" :size="17" /></span>
        <div>
          <strong>延期推演</strong>
          <p>模拟单项任务延期后对下游任务与固定里程碑的影响，不会改动排期。</p>
        </div>
        <div class="ai-cap-side">
          <span class="ai-tag read">{{ store.canDelayImpact ? '只读' : store.projectId ? '需项目权限' : '选择项目后可用' }}</span>
          <button v-if="store.canDelayImpact" type="button" class="ai-card-btn quiet" @click="store.openDelayImpact()">
            试试
          </button>
        </div>
      </article>
      <p class="ai-cap-quote">任务名称和被明确提交的描述可能发给已批准的模型。请不要粘贴密钥或未获准的内容。</p>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useAiAssistantStore } from '@/stores/aiAssistant'

const store = useAiAssistantStore()
const back = ref<HTMLButtonElement>()
const list = computed(() => store.catalog())

onMounted(() => back.value?.focus())
</script>
