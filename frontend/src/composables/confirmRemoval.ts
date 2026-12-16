import { ElMessageBox } from 'element-plus'

// 不可撤销操作默认聚焦取消，避免回车重复触发确认。
export function confirmRemoval(message: string, title = '确认删除') {
  const result = ElMessageBox.confirm(message, title, {
    type: 'warning',
    autofocus: false,
    closeOnClickModal: false,
    confirmButtonClass: 'el-button--danger',
    confirmButtonText: '删除',
    cancelButtonClass: 'cancel-removal',
    cancelButtonText: '取消',
  })
  requestAnimationFrame(() => document.querySelector<HTMLElement>('.el-message-box .cancel-removal')?.focus())
  return result.then(
    () => true,
    () => false,
  )
}
