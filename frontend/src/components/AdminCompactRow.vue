<template>
  <li class="compact-row" :class="{ expanded }">
    <component
      :is="taskId ? 'button' : 'div'"
      class="summary-cell"
      :data-task="taskId"
      :aria-pressed="taskId ? selected === taskId : undefined"
      @click="taskId && openDetail(taskId)"
    >
      <span class="main-text">{{ title }}</span>
      <span class="badge">{{ badge }}</span>
      <span class="secondary"><slot /></span>
      <span v-if="expanded" class="secondary"><slot name="extra" /></span>
    </component>
    <el-dropdown trigger="click" placement="bottom-end" popper-class="touch-menu">
      <el-button class="icon-btn" :aria-label="'更多操作，' + title">
        <HubIcon name="more" />
      </el-button>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item @click="expanded = !expanded">
            {{ expanded ? '收起信息' : '展开全部信息' }}
          </el-dropdown-item>
          <el-dropdown-item v-if="!taskId" @click="$emit('edit')">
            编辑
          </el-dropdown-item>
          <el-dropdown-item divided :disabled="disableDelete" @click="$emit('remove')">
            <span :class="{ danger: !disableDelete }">删除</span>
          </el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>
  </li>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { openDetail, selected } from '@/composables/useTaskSelection'

defineProps<{ title: string; badge: string; taskId?: string; disableDelete?: boolean }>()
defineEmits(['edit', 'remove'])
const expanded = ref(false)
</script>

<style scoped>
.compact-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 44px;
  align-items: center;
  gap: 6px;
  padding: 4px 8px;
  border-bottom: 1px solid var(--border);
}
.summary-cell {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: 4px 8px;
  padding: 6px;
  min-width: 0;
  border-radius: var(--radius-sm);
  text-align: left;
}
.summary-cell[aria-pressed='true'] {
  background: var(--primary-bg);
  box-shadow: inset 3px 0 var(--primary);
}
.main-text {
  font-weight: 600;
}
.secondary {
  grid-column: 1 / -1;
  color: var(--text-secondary);
  font-size: 13px;
}
.main-text,
.secondary {
  overflow-wrap: anywhere;
}
.compact-row:not(.expanded) :is(.main-text, .secondary) {
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.badge {
  color: var(--primary);
  font-size: 13px;
  font-weight: 600;
  max-width: 6em;
  overflow-wrap: anywhere;
}
.danger {
  color: var(--danger);
}
</style>
