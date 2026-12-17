<template>
  <section class="ai-admin" aria-label="AI 配置">
    <header class="ai-admin-heading">
      <div>
        <h2>模型与数据外发</h2>
        <p>这里只管理可选的模型增强。关闭模型不会影响已启用的本地规则。</p>
      </div>
      <el-button :disabled="loading || saving" @click="reload">重新加载</el-button>
    </header>
    <el-alert v-if="error" :title="error" type="warning" show-icon :closable="false" />
    <div v-if="loading" role="status">正在加载 AI 配置…</div>
    <el-alert v-else-if="config && (!config.providers?.length || !config.apiEndpoint)" title="当前后端不支持自定义模型配置，请使用升级后的内测入口。" type="info" show-icon :closable="false" />
    <template v-else-if="config && draft">
      <div class="ai-admin-status">
        <el-tag :type="config.environmentEnabled ? 'success' : 'info'">{{ config.environmentEnabled ? '服务端允许模型' : '服务端模型总开关未开' }}</el-tag>
        <el-tag :type="config.credentialConfigured ? 'success' : 'info'">{{ config.credentialConfigured ? '当前地址凭据已配置' : '当前地址未配置凭据' }}</el-tag>
        <el-tag type="info">已保存服务商：{{ config.providers.find(item => item.id === config?.provider)?.label }}</el-tag>
      </div>
      <el-alert v-if="!config.available" title="配置存储未初始化。应用迁移后可编辑，当前不会请求外部模型。" type="info" show-icon :closable="false" />
      <el-form label-position="top" :disabled="saving || !config.available" @submit.prevent="save">
        <div class="ai-model-selectors">
          <el-form-item label="模型服务商">
            <el-select :model-value="draft.provider" aria-label="模型服务商" @change="switchProvider">
              <el-option v-for="item in config.providers" :key="item.id" :label="item.label" :value="item.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="模型型号">
            <el-select v-model="draft.modelName" filterable allow-create default-first-option aria-label="模型型号" placeholder="选择或输入模型标识">
              <el-option v-for="model in selectedProvider?.models" :key="model" :label="model" :value="model" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="API 地址">
          <el-input v-model="draft.apiEndpoint" aria-label="API 地址" maxlength="470" autocomplete="off" spellcheck="false" placeholder="https://example.com/v1" />
          <p class="field-hint">支持 HTTPS Base URL 或完整 Chat Completions 地址。智谱官方 Coding API 可直接使用；第三方网关需由部署方批准。</p>
        </el-form-item>
        <el-form-item label="API Key">
          <el-input v-model="pendingKey" type="password" aria-label="API Key" maxlength="512" autocomplete="new-password" spellcheck="false"
            :disabled="!config.keyStorageAvailable || clearKey" :placeholder="destinationChanged ? '输入新地址对应的 Key' : '留空则不修改'" />
          <el-checkbox v-if="config.credentialStored && !destinationChanged" v-model="clearKey" :disabled="!!pendingKey">清除已保存的 Key</el-checkbox>
          <p class="field-hint">{{ config.keyStorageAvailable ? '加密保存，不会回显。更换 API 地址不会沿用旧 Key。' : '服务端未配置加密存储，不能在此保存 Key。' }}</p>
        </el-form-item>
        <el-form-item label="深度思考">
          <el-select v-model="draft.thinkingMode" aria-label="深度思考">
            <el-option label="关闭" value="disabled" />
            <el-option label="开启" value="enabled" />
            <el-option label="跟随模型默认" value="providerDefault" />
          </el-select>
          <p class="field-hint">部分模型不支持关闭；如果服务商不接受思考参数，可选「跟随模型默认」。</p>
        </el-form-item>
        <el-alert v-if="destinationChanged" class="provider-notice" title="先保存新地址或服务商，再重新选择场景和授权项目。旧授权不会带过去。" type="info" show-icon :closable="false" />
        <el-alert v-else-if="!config.endpointAllowed" class="provider-notice" title="当前第三方地址尚未批准，可以保存配置，但不能启用或测试。" type="info" show-icon :closable="false" />
        <el-form-item label="允许模型增强">
          <el-switch v-model="draft.enabled" :disabled="destinationChanged || (!draft.enabled && (!config.environmentEnabled || !config.endpointAllowed || (!config.credentialConfigured && !pendingKey)))" aria-label="允许模型增强" />
        </el-form-item>
        <el-form-item label="增强场景">
          <el-checkbox-group v-model="draft.scenes" :disabled="destinationChanged" aria-label="增强场景">
            <el-checkbox value="decompose">自然语言建单</el-checkbox>
            <el-checkbox value="schedule">排程推荐</el-checkbox>
            <el-checkbox value="copilot">项目问答</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item label="允许发送数据的项目">
          <el-select v-model="draft.projects" :disabled="destinationChanged" multiple collapse-tags filterable aria-label="允许发送数据的项目" placeholder="未选择则不发送项目证据">
            <el-option v-for="id in config.allowedProjects" :key="id" :label="projectName(id)" :value="id" />
          </el-select>
        </el-form-item>
        <p class="ai-admin-note">项目直接从系统读取，默认不授权。勾选项目表示允许向外部模型发送该场景所需的最小上下文；内置地址也可使用其服务端环境密钥；环境密钥不会发送到自定义地址。日志草稿的可选外部模型单独由部署配置控制。</p>
        <el-button native-type="submit" type="primary" :loading="saving" :disabled="!dirty">保存 AI 配置</el-button>
        <el-button :loading="testing" :disabled="!!dirty || !config.enabled || !config.environmentEnabled || !config.endpointAllowed || !config.credentialConfigured" @click="testConnection">测试连接（只发测试文本）</el-button>
        <p v-if="testResult" role="status" class="ai-admin-note">{{ testResult }}</p>
      </el-form>
    </template>
    <section v-if="metrics" class="ai-admin-metrics" aria-label="模型调用统计">
      <h3>模型调用</h3>
      <dl>
        <div><dt>尝试</dt><dd>{{ metrics.attempted }}</dd></div>
        <div><dt>成功</dt><dd>{{ metrics.succeeded }}</dd></div>
        <div><dt>失败</dt><dd>{{ metrics.failed }}</dd></div>
        <div><dt>被限制</dt><dd>{{ metrics.rejected }}</dd></div>
      </dl>
      <p>当前实例的计数，不记录任务正文或密钥。</p>
    </section>
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { aiAdminApi, type AiAdminConfig, type AiAdminMetrics, type AiAdminWrite, type AiProviderId } from '@/api/aiAdmin'
import { useAuthStore, useProjectStore } from '@/stores'

const auth = useAuthStore()
const projects = useProjectStore()
const config = ref<AiAdminConfig>()
const draft = ref<AiAdminWrite>()
const metrics = ref<AiAdminMetrics>()
const loading = ref(false)
const saving = ref(false)
const testing = ref(false)
const testResult = ref('')
const error = ref('')
const pendingKey = ref('')
const clearKey = ref(false)
let active: AbortController | undefined
let generation = 0
const dirty = computed(() => draft.value && config.value && (!!pendingKey.value || clearKey.value || JSON.stringify(draft.value) !== JSON.stringify(fields(config.value))))

const selectedProvider = computed(() => config.value?.providers?.find((item) => item.id === draft.value?.provider))
const destinationChanged = computed(() => !!(draft.value && config.value && (draft.value.provider !== config.value.provider || draft.value.apiEndpoint.trim() !== config.value.apiEndpoint)))
watch(destinationChanged, (changed) => { if (changed) { pendingKey.value = ''; clearKey.value = false } })
function switchProvider(provider: AiProviderId) {
  if (!draft.value || provider === draft.value.provider) return
  if (config.value && provider === config.value.provider) {
    draft.value = fields(config.value)
  } else {
    draft.value = { ...draft.value, provider, apiEndpoint: config.value?.providers.find((item) => item.id === provider)?.defaultEndpoint ?? '', modelName: config.value?.providers.find((item) => item.id === provider)?.models[0] ?? '', enabled: false, scenes: [], projects: [] }
  }
  pendingKey.value = ''
  clearKey.value = false
  error.value = ''
  testResult.value = ''
}
function fields(data: AiAdminConfig): AiAdminWrite {
  return { version: data.version, provider: data.provider, apiEndpoint: data.apiEndpoint, thinkingMode: data.thinkingMode, modelName: data.modelName, enabled: data.enabled, scenes: [...data.scenes], projects: [...data.projects] }
}
function projectName(id: string) {
  return projects.projects.find((p) => p.projectId === id)?.name || id
}
function setConfig(data: AiAdminConfig) {
  config.value = data
  draft.value = fields(data)
  pendingKey.value = ''
  clearKey.value = false
}
function reset() {
  generation++
  active?.abort()
  active = undefined
  config.value = undefined
  draft.value = undefined
  pendingKey.value = ''
  clearKey.value = false
  metrics.value = undefined
  error.value = ''
  loading.value = false
  saving.value = false
  testing.value = false
  testResult.value = ''
}
async function reload() {
  if (!auth.isAdmin || saving.value) return
  reset()
  const request = new AbortController()
  active = request
  loading.value = true
  try {
    const results = await Promise.allSettled([aiAdminApi.config(request.signal), aiAdminApi.metrics(request.signal)])
    if (active !== request) return
    const [settings, counters] = results
    if (settings.status === 'fulfilled' && settings.value.data) setConfig(settings.value.data)
    else error.value = '无法读取 AI 配置。请确认后端已更新并完成迁移。'
    if (counters.status === 'fulfilled') metrics.value = counters.value.data
  } finally {
    if (active === request) {
      active = undefined
      loading.value = false
    }
  }
}
async function save() {
  if (!draft.value || !config.value?.available || !dirty.value || !auth.isAdmin || saving.value) return
  if (!destinationChanged.value && draft.value.enabled && (!draft.value.modelName.trim() || !draft.value.scenes.length || !draft.value.projects.length)) {
    error.value = '启用模型前，请选择模型型号，并选择场景和获准项目。'
    return
  }
  if (!draft.value.apiEndpoint.trim()) {
    error.value = '请输入 HTTPS API 地址。'
    return
  }
  const payload = { ...draft.value, apiEndpoint: draft.value.apiEndpoint.trim(), modelName: draft.value.modelName.trim(),
    apiKey: pendingKey.value || undefined, clearApiKey: clearKey.value }
  if (destinationChanged.value) {
    payload.enabled = false
    payload.scenes = []
    payload.projects = []
  }
  const stamp = generation
  saving.value = true
  error.value = ''
  try {
    const { data } = await aiAdminApi.save(payload)
    if (stamp === generation && auth.isAdmin) {
      setConfig(data)
      testResult.value = ''
      ElMessage.success('AI 配置已保存')
    }
  } catch (err) {
    if (stamp === generation) {
      error.value = (err as { status?: number })?.status === 409
        ? '其他管理员已更新配置。请重新加载后再编辑。'
        : '保存失败。请检查 API 地址、密钥配置、模型标识或授权项目。'
    }
  } finally {
    if (stamp === generation) saving.value = false
  }
}
async function testConnection() {
  if (!auth.isAdmin || testing.value || saving.value || dirty.value || !config.value?.enabled) return
  const stamp = generation
  testing.value = true
  testResult.value = ''
  try {
    const { data } = await aiAdminApi.testConnection()
    if (stamp === generation) testResult.value = data.ok ? `连接正常，耗时 ${data.elapsedMs} 毫秒。` : '未收到有效响应，请检查模型及配额。'
  } catch {
    if (stamp === generation) testResult.value = '暂时无法测试连接。'
  } finally {
    if (stamp === generation) testing.value = false
  }
}
watch(() => [auth.isAdmin, auth.memberId], () => { reset(); if (auth.isAdmin) void reload() }, { immediate: true, flush: 'sync' })
onBeforeUnmount(reset)
</script>

<style scoped>
.ai-admin { overflow: auto; height: 100%; padding: 20px; display: flex; flex-direction: column; gap: 14px; }
.ai-admin-heading { display: flex; justify-content: space-between; align-items: start; gap: 12px; }
.ai-admin-heading p, .ai-admin-note, .ai-admin-metrics p { color: var(--text-secondary); }
.ai-admin-status { display: flex; gap: 6px; flex-wrap: wrap; }
.ai-admin .el-form, .ai-admin-metrics { background: var(--bg); border: 1px solid var(--border); border-radius: 12px; padding: 16px; max-width: 760px; }
.ai-admin-note { margin-bottom: 10px; }
.ai-model-selectors { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(220px, 100%), 1fr)); gap: 0 12px; }
.ai-model-selectors .el-select { width: 100%; }
.field-hint { color: var(--text-secondary); line-height: 1.5; margin-top: 6px; width: 100%; }
.provider-notice { margin-bottom: 16px; }
.ai-admin-metrics dl { display: grid; grid-template-columns: repeat(auto-fit, minmax(75px, 1fr)); gap: 8px; margin: 8px 0; }
.ai-admin-metrics dd { font-size: 22px; font-weight: 650; }
</style>
