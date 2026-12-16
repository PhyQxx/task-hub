<template>
  <el-select ref="select" class="filter-control" popper-class="touch-menu" :aria-label="label">
    <slot />
  </el-select>
</template>

<script setup lang="ts">
import { ref, watchPostEffect } from 'vue'
import type { SelectInstance } from 'element-plus'

defineProps<{ label: string }>()
const select = ref<SelectInstance>()

// 非搜索型 el-select 的只读输入值为空，选中项另绘在旁边。把当前值作为描述，保持字段名固定。
watchPostEffect(() => {
  const control = select.value
  control?.inputRef?.setAttribute('aria-description', String(control.selectedLabel || '未选择'))
})
defineExpose({ focus: () => select.value?.focus() })
</script>
