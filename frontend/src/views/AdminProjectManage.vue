<template>
  <div class="project-manage">
    <Teleport to="#tools">
      <el-button type="primary" size="small" @click="openCreate">
        + 新建全站项目
      </el-button>
    </Teleport>
    <div v-if="loadError" class="alert" role="alert">
      项目加载失败 <el-button @click="fetchProjects" link type="primary">
        重试
      </el-button>
    </div>

    <div class="card table-card">
      <ul v-if="compact" v-loading="loading" class="compact-table">
        <AdminCompactRow
          v-for="row in projects"
          :key="row.projectId"
          :title="row.name"
          :badge="row.stats.completion + '%'"
          @edit="editProject(row)"
          @remove="handleDelete(row)"
        >
          {{ projectStatus(row.status) }} · {{ row.ownerNickname || row.ownerId || '系统' }} · ID {{ row.projectId }}
          <template #extra>
            {{ row.description || '暂无描述' }}<br>
            待处理 {{ row.stats.todo }} · 进行中 {{ row.stats.doing }} · 已完成 {{ row.stats.done }} · 已阻塞 {{ row.stats.blocked }}
          </template>
        </AdminCompactRow>
        <li v-if="!loading && !loadError && !projects.length" class="empty-state" role="status">
          暂无数据
        </li>
      </ul>
      <el-table v-else v-loading="loading" :data="projects" style="width: 100%" height="100%">
        <el-table-column label="项目名称" min-width="200">
          <template #default="{ row }">
            <div class="project-cell">
              <span class="p-icon"><HubIcon name="folder" /></span>
              <div class="p-info">
                <div class="p-name">
                  {{ row.name }}
                </div>
                <div class="p-desc">
                  {{ row.description || '暂无描述' }}
                </div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="进度" width="180">
          <template #default="{ row }">
            <div class="progress-cell">
              <el-progress :percentage="row.stats?.completion || 0" :stroke-width="6" />
            </div>
          </template>
        </el-table-column>
        <el-table-column label="任务分布" width="220">
          <template #default="{ row }">
            <div class="task-stats">
              <span class="stat-tag todo" title="待处理">{{ row.stats?.todo || 0 }}</span>
              <span class="stat-tag doing" title="进行中">{{ row.stats?.doing || 0 }}</span>
              <span class="stat-tag done" title="已完成">{{ row.stats?.done || 0 }}</span>
              <span v-if="row.stats?.blocked" class="stat-tag blocked" title="已阻塞">{{ row.stats?.blocked }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="负责人" width="120">
          <template #default="{ row }">
            <span class="owner-name">{{ row.ownerNickname || row.ownerId || '系统' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="124" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="editProject(row)">
              编辑
            </el-button>
            <el-button link type="danger" @click="handleDelete(row)">
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog
      v-model="showDialog"
      :close-on-click-modal="false"
      :show-close="!saving"
      :close-on-press-escape="!saving"
      :title="isEdit ? '编辑项目' : '新建项目'"
      width="480px"
      @opened="dialogFocus?.focus()"
    >
      <el-form :model="form" label-position="top">
        <el-form-item label="项目名称" required>
          <el-input ref="dialogFocus" v-model="form.name" placeholder="请输入项目名称" />
        </el-form-item>
        <el-form-item label="项目描述">
          <el-input v-model="form.description" type="textarea" :rows="3" placeholder="简述项目目标与背景..." />
        </el-form-item>
        <div v-if="isEdit">
          <el-form-item label="状态">
            <el-select v-model="form.status" style="width: 100%">
              <el-option value="planning" label="筹备中" />
              <el-option value="active" label="进行中" />
              <el-option value="completed" label="已结项" />
              <el-option value="archived" label="已归档" />
            </el-select>
          </el-form-item>
        </div>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="showDialog = false">
          取消
        </el-button>
        <el-button type="primary" :loading="saving" @click="saveProject">
          确认保存
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import AdminCompactRow from '@/components/AdminCompactRow.vue'
import { useCompactTable } from '@/composables/useCompactTable'
import { confirmRemoval } from '@/composables/confirmRemoval'
import { ref, onMounted, onBeforeUnmount, reactive } from 'vue'
import { useProjectStore } from '@/stores'
import { projectApi, taskApi, memberApi } from '@/api'
import { isHandledApiError } from '@/api/sessionGuard'
import { ElMessage } from 'element-plus'

const compact = useCompactTable()
const projectStore = useProjectStore()
const projects = ref<any[]>([])
const loadError = ref(false)
const dialogFocus = ref()
const loading = ref(false)
const saving = ref(false)
const showDialog = ref(false)
const isEdit = ref(false)

const form = reactive({
  id: '',
  name: '',
  description: '',
  status: 'active',
})

function projectStatus(status?: string) {
  const labels: Record<string, string> = { planning: '筹备中', active: '进行中', completed: '已结项', archived: '已归档' }
  return status ? labels[status.toLowerCase()] || status : '—'
}

async function fetchProjects() {
  loadError.value = false
  loading.value = true
  try {
    const [pRes, tRes, mRes] = await Promise.all([projectApi.list(), taskApi.listAll(), memberApi.list()])

    const allTasks = tRes.data || []
    const allMembers = mRes.data || []

    projects.value = (pRes.data || []).map((p: any) => {
      const pid = p.projectId || p.id
      const pTasks = allTasks.filter((t: any) => (t.projectId || t.project_id) === pid)
      const total = pTasks.length
      const done = pTasks.filter((t: any) => t.status === 'DONE').length
      const owner = allMembers.find((m) => m.memberId === p.ownerId)

      return {
        ...p,
        projectId: pid,
        ownerNickname: owner ? owner.nickname : p.ownerId,
        stats: {
          total,
          done,
          todo: pTasks.filter((t: any) => t.status === 'TODO').length,
          doing: pTasks.filter((t: any) => t.status === 'IN_PROGRESS').length,
          blocked: pTasks.filter((t: any) => t.status === 'BLOCKED').length,
          completion: total ? Math.round((done / total) * 100) : 0,
        },
      }
    })
  } catch {
    loadError.value = true
  } finally {
    loading.value = false
  }
}

function openCreate() {
  isEdit.value = false
  Object.assign(form, { id: '', name: '', description: '', status: 'active' })
  showDialog.value = true
}

function editProject(row: any) {
  isEdit.value = true
  Object.assign(form, {
    id: row.projectId,
    name: row.name,
    description: row.description || '',
    status: row.status || 'active',
  })
  showDialog.value = true
}

async function saveProject() {
  if (!form.name.trim()) {
    ElMessage.warning('项目名称不能为空')
    return
  }

  saving.value = true
  try {
    if (isEdit.value) {
      await projectApi.update(form.id, {
        name: form.name,
        description: form.description,
        status: form.status as any,
      })
    } else {
      await projectApi.create({
        name: form.name,
        description: form.description,
      })
    }
    ElMessage.success('保存成功')
    showDialog.value = false
    fetchProjects()
    projectStore.fetchProjects().catch(() => ElMessage.error('项目导航更新失败'))
  } catch (e: any) {
    if (!isHandledApiError(e)) ElMessage.error(e.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function handleDelete(p: any) {
  try {
    if (!(await confirmRemoval(`确定要删除项目「${p.name}」及其所有关联任务吗？此操作不可逆。`))) return
    await projectApi.delete(p.projectId)
    ElMessage.success('项目已删除')
    fetchProjects()
    projectStore.fetchProjects().catch(() => ElMessage.error('项目导航更新失败'))
  } catch (e) {
    if (!isHandledApiError(e) && e instanceof Error) ElMessage.error(e.message || '操作失败')
  }
}

onMounted(() => {
  fetchProjects()
  window.addEventListener('projects-updated', fetchProjects)
})
onBeforeUnmount(() => window.removeEventListener('projects-updated', fetchProjects))
</script>

<style scoped>
.project-cell {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}
.p-icon {
  font-size: 18px;
  margin-top: 2px;
}
.p-name {
  font-size: 14px;
  font-weight: 700;
  color: var(--text);
}
.p-desc {
  font-size: 12px;
  color: var(--text-faint);
  margin-top: 2px;
  display: -webkit-box;
  -webkit-line-clamp: 1;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.task-stats {
  display: flex;
  gap: 4px;
}
.stat-tag {
  font-size: 12px;
  font-weight: 800;
  padding: 1px 6px;
  border-radius: 4px;
  color: var(--bg);
  min-width: 24px;
  text-align: center;
  cursor: help;
}
.stat-tag.todo {
  background: var(--text-secondary);
}
.stat-tag.doing {
  background: var(--primary);
}
.stat-tag.done {
  background: var(--success);
}
.stat-tag.blocked {
  background: var(--danger);
}
.owner-name {
  font-size: 12px;
  color: var(--text-secondary);
  font-weight: 600;
}
</style>
