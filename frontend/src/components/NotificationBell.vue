<template>
  <div class="notification-bell">
    <button class="icon-btn" aria-label="通知" title="通知" @click.stop="togglePanel">
      <el-badge :value="notificationStore.unreadCount" :hidden="!notificationStore.unreadCount" :max="99">
        <HubIcon name="bell" />
      </el-badge>
    </button>

    <!-- 通知面板 -->
    <div v-if="showPanel" class="notification-panel" @click.stop>
      <div class="panel-header">
        <span class="panel-title">通知</span>
        <el-button v-if="notificationStore.unreadCount" text size="small" @click="notificationStore.markAllAsRead()">
          全部已读
        </el-button>
      </div>

      <div class="panel-body">
        <div v-if="!notificationStore.notifications.length" class="empty-notice">
          暂无通知
        </div>
        <div
          v-for="n in notificationStore.notifications"
          :key="n.id"
          class="notice-item"
          tabindex="0"
          :class="{ unread: !n.read }"
          @keydown.enter="notificationStore.markAsRead(n.id)"
          @click="notificationStore.markAsRead(n.id)"
        >
          <div class="notice-icon">
            <HubIcon name="bell" />
          </div>
          <div class="notice-content">
            <div class="notice-title">
              {{ n.title }}
            </div>
            <div class="notice-message">
              {{ n.message }}
            </div>
            <div class="notice-time">
              {{ n.time }}
            </div>
          </div>
        </div>
      </div>

      <div v-if="notificationStore.notifications.length" class="panel-footer">
        <el-button text size="small" @click="notificationStore.clearAll()">
          清除全部
        </el-button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, onBeforeUnmount } from 'vue'
import { useNotificationStore } from '@/stores'

const notificationStore = useNotificationStore()
const showPanel = ref(false)

function togglePanel() {
  showPanel.value = !showPanel.value
}

function dismiss(e: Event) {
  if (showPanel.value && (!(e instanceof KeyboardEvent) || e.key === 'Escape')) {
    showPanel.value = false
    if (e instanceof KeyboardEvent) e.preventDefault()
  }
}
document.addEventListener('click', dismiss)
document.addEventListener('keydown', dismiss)
onBeforeUnmount(() => {
  document.removeEventListener('click', dismiss)
  document.removeEventListener('keydown', dismiss)
})
</script>
<style scoped>
.notification-bell {
  position: relative;
  cursor: pointer;
  padding: 4px;
}
.bell-icon {
  font-size: 18px;
}
.notification-panel {
  position: fixed;
  left: 12px;
  bottom: 60px;
  max-height: min(480px, 100dvh - 80px);
  background: var(--bg);
  border: 1px solid var(--border);
  border-radius: 10px;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.12);
  z-index: 1000;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
.panel-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 16px;
  border-bottom: 1px solid var(--border);
}
.panel-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--text);
}
.panel-body {
  flex: 1;
  overflow-y: auto;
  max-height: 380px;
}
.empty-notice {
  text-align: center;
  padding: 32px 0;
  color: var(--text-secondary);
  font-size: 13px;
}
.notice-item {
  display: flex;
  gap: 10px;
  padding: 10px 16px;
  cursor: pointer;
  transition: background 0.15s;
}
.notice-item:hover {
  background: var(--nav);
}
.notice-item.unread {
  background: rgba(51, 112, 255, 0.04);
}
.notice-icon {
  font-size: 16px;
  flex-shrink: 0;
  margin-top: 2px;
}
.notice-content {
  flex: 1;
  min-width: 0;
}
.notice-title {
  font-size: 13px;
  font-weight: 500;
  color: var(--text);
}
.notice-message {
  font-size: 12px;
  color: var(--text-secondary);
  margin-top: 2px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.notice-time {
  font-size: 11px;
  color: var(--text-secondary);
  margin-top: 4px;
}
.panel-footer {
  padding: 8px 16px;
  border-top: 1px solid var(--border);
  text-align: center;
}
</style>
