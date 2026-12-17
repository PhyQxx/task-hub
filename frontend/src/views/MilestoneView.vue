<template>
  <div class="milestone-view">
    <Teleport to="#tools">
      <el-button v-if="canManage && projectStore.currentProjectId" type="primary" size="small" @click="create">
        + 新建里程碑
      </el-button>
    </Teleport>
    <div v-if="loadError" class="alert" role="alert">
      里程碑加载失败 <el-button @click="loadMilestones" link type="primary">
        重试
      </el-button>
    </div>

    <div v-loading="loading" class="milestone-grid">
      <div v-for="m in milestones" :key="m.milestoneId" class="milestone-card">
        <div class="card-indicator" :style="{ background: m.color || 'var(--primary)' }" />
        <div class="card-body">
          <div class="card-header">
            <h3 class="milestone-name">
              {{ m.name }}
            </h3>
            <div v-if="canManage" class="milestone-actions">
              <el-button class="icon-btn" aria-label="编辑里程碑" @click="openEdit(m)">
                <HubIcon name="edit" />
              </el-button>
              <el-button class="icon-btn text-danger" aria-label="删除里程碑" @click="handleDelete(m)">
                <HubIcon name="trash" />
              </el-button>
            </div>
          </div>

          <div class="milestone-meta">
            <span class="meta-item">
              <span class="meta-icon"><HubIcon name="calendar" /></span>
              {{ m.targetDate || '未设置日期' }}
            </span>
            <span v-if="m.taskCount !== undefined" class="meta-item">
              <span class="meta-icon"><HubIcon name="logo" /></span>
              {{ m.taskCount || 0 }} 个关联任务
            </span>
          </div>

          <p v-if="m.description" class="milestone-desc">
            {{ m.description }}
          </p>
        </div>
      </div>

      <div v-if="!loadError && !loading && milestones.length === 0" class="empty-state">
        <div class="empty-icon">
          <HubIcon name="milestone" :size="32" />
        </div>
        <p class="empty-text">
          {{ projectStore.currentProjectId ? '暂无里程碑数据' : '选择项目查看里程碑' }}
        </p>
        <el-button
          v-if="canManage && projectStore.currentProjectId"
          type="primary"
          size="small"
          style="margin-top: 12px"
          @click="create"
        >
          点击创建
        </el-button>
      </div>
    </div>

    <el-dialog
      v-model="showCreate"
      :close-on-click-modal="false"
      :show-close="!saving"
      :close-on-press-escape="!saving"
      :title="editMilestone ? '编辑里程碑' : '新建里程碑'"
      width="480px"
      destroy-on-close
      @opened="dialogFocus?.focus()"
    >
      <el-form :model="form" label-position="top">
        <el-form-item label="名称" required>
          <el-input ref="dialogFocus" v-model="form.name" placeholder="例如：Beta 版本发布" />
        </el-form-item>
        <div class="form-grid">
          <el-form-item label="目标日期" required>
            <el-date-picker
              v-model="form.targetDate"
              type="date"
              format="YYYY-MM-DD"
              value-format="YYYY-MM-DD"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="主题色">
            <div class="color-picker">
              <button
                v-for="c in colorOptions"
                :key="c"
                :aria-label="c"
                :aria-pressed="form.color === c"
                type="button"
                class="color-dot"
                :style="{ background: c }"
                :class="{ active: form.color === c }"
                @click="form.color = c"
              />
            </div>
          </el-form-item>
        </div>
        <el-form-item label="里程碑说明">
          <el-input v-model="form.description" type="textarea" :rows="3" placeholder="详细说明里程碑的具体目标..." />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="showCreate = false">
          取消
        </el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">
          保存里程碑
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { confirmRemoval } from '@/composables/confirmRemoval'
import { ref, onMounted, watch, computed } from 'vue'
import { ElMessage } from 'element-plus'
import { milestoneApi } from '@/api'
import { isHandledApiError } from '@/api/sessionGuard'
import { canManageMilestone } from '@/utils/permissions'
import { useProjectStore, useAuthStore } from '@/stores'

const projectStore = useProjectStore()
const auth = useAuthStore()
const canManage = computed(() => canManageMilestone(auth.role))
function create() {
  if (!canManage.value) return
  editMilestone.value = null
  form.value = { name: '', targetDate: '', color: '#5B8DEF', description: '' }
  showCreate.value = true
}
watch(
  () => projectStore.currentProjectId,
  () => {
    milestones.value = []
    loadMilestones()
  },
)
const milestones = ref<any[]>([])
const loadError = ref(false)
const dialogFocus = ref()
const loading = ref(false)
const showCreate = ref(false)
const editMilestone = ref<any>(null)
const saving = ref(false)

const form = ref({
  name: '',
  targetDate: '',
  color: '#5B8DEF',
  description: '',
})

const colorOptions = ['#5B8DEF', '#32d583', '#f5a623', '#ec5f5f', '#8b5cf6', '#ec4899', '#32323c', '#06b6d4']

async function loadMilestones() {
  loadError.value = false
  const pid = projectStore.currentProjectId
  if (!pid) return
  loading.value = true
  try {
    const res = await milestoneApi.list(pid)
    if (pid === projectStore.currentProjectId) milestones.value = res.data || []
  } catch (e: any) {
    loadError.value = true
  } finally {
    loading.value = false
  }
}

function openEdit(m: any) {
  if (!canManage.value) return
  editMilestone.value = m
  form.value = {
    name: m.name || '',
    targetDate: m.targetDate || '',
    color: m.color || '#5B8DEF',
    description: m.description || '',
  }
  showCreate.value = true
}

async function handleSave() {
  if (!canManage.value) return
  if (!form.value.name.trim() || !form.value.targetDate) {
    ElMessage.warning('请填写必填项')
    return
  }
  saving.value = true
  try {
    const pid = projectStore.currentProjectId
    if (!pid) {
      ElMessage.warning('请先选择项目')
      return
    }

    if (editMilestone.value) {
      if (!confirm('当前服务通过删除原里程碑并重新创建来保存修改，原有任务关联可能失效。确定继续吗？')) return
      await milestoneApi.delete(editMilestone.value.milestoneId)
    }
    await milestoneApi.create({
      projectId: pid,
      name: form.value.name.trim(),
      targetDate: form.value.targetDate,
      color: form.value.color,
      description: form.value.description,
    })
    ElMessage.success('操作成功')
    showCreate.value = false
    editMilestone.value = null
    form.value = { name: '', targetDate: '', color: '#5B8DEF', description: '' }
    await loadMilestones()
  } catch (e: any) {
    if (!isHandledApiError(e)) ElMessage.error(e?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function handleDelete(m: any) {
  if (!canManage.value) return
  if (!(await confirmRemoval(`确认删除里程碑「${m.name}」？`))) return
  try {
    await milestoneApi.delete(m.milestoneId)
    ElMessage.success('已删除')
    await loadMilestones()
  } catch (e: any) {
    if (!isHandledApiError(e)) ElMessage.error(e?.message || '删除失败')
  }
}

onMounted(() => {
  loadMilestones()
})
</script>
