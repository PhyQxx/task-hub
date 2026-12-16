<template>
  <aside class="navigation" aria-label="工作区">
    <header class="brand">
      <HubIcon name="logo" :size="22" />任务舱
      <button class="icon-btn" aria-label="收起导航" title="收起导航" @click="$emit('close')">
        <HubIcon name="sidebar" :size="19" />
      </button>
    </header>
    <div class="picker">
      <HubIcon name="folder" />
      <select
        :value="projects.currentProjectId"
        aria-label="切换项目"
        :title="projects.currentProject?.name"
        @change="onChange"
      >
        <option value="">
          所有项目概览
        </option>
        <option v-for="p in projects.projects" :key="p.projectId" :value="p.projectId">
          {{ p.name }}
        </option>
      </select>
      <HubIcon name="down" :size="14" />
    </div>
    <nav>
      <section v-for="group in groups" :key="group.title">
        <button class="section-label" :aria-expanded="!folded[group.title]" @click="toggle(group.title)">
          <HubIcon name="down" :size="13" />{{ group.title }}
          <span v-if="folded[group.title]">{{ group.pages.find((p) => p.path === route.path)?.label }}</span>
        </button>
        <template v-if="!folded[group.title]">
          <router-link v-for="p in group.pages" :key="p.path" :to="p.path" @click="$emit('navigate')">
            <HubIcon :name="p.icon" />{{ p.label }}
          </router-link>
          <template v-if="group.title === '项目'">
            <div
              v-for="p in projects.projects"
              :key="p.projectId"
              class="nav-project"
              :class="{ chosen: p.projectId === projects.currentProjectId }"
            >
              <button
                :title="p.name"
                :aria-pressed="p.projectId === projects.currentProjectId"
                @click="choose(p.projectId)"
              >
                <HubIcon name="folder" /><span>{{ p.name }}</span>
              </button>
              <button v-if="admin" class="icon-btn" :aria-label="'编辑项目 ' + p.name" @click="$emit('edit', p)">
                <HubIcon name="edit" :size="15" />
              </button>
            </div>
            <button v-if="admin" class="nav-add" @click="$emit('edit')">
              <HubIcon name="add" />新建项目
            </button>
          </template>
        </template>
      </section>
    </nav>
    <footer>
      <el-dropdown trigger="click">
        <button class="profile">
          <el-avatar :size="26">
            {{ auth.nickname?.slice(0, 1) }}
          </el-avatar><span>{{ auth.nickname || '用户' }}</span><HubIcon name="down" :size="13" />
        </button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item @click="auth.logout()">
              退出登录
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
      <NotificationBell />
      <button class="icon-btn" :title="themeLabel" :aria-label="themeLabel" @click="ui.toggleTheme">
        <HubIcon :name="ui.theme" />
      </button>
    </footer>
  </aside>
</template>
<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useAuthStore, useProjectStore, useUIStore } from '@/stores'
import NotificationBell from './NotificationBell.vue'
import { pages } from '@/navigation'
const emit = defineEmits(['close', 'navigate', 'choose', 'edit'])
const auth = useAuthStore(),
  projects = useProjectStore(),
  ui = useUIStore(),
  route = useRoute()
const admin = computed(() => auth.role === 'admin')
const groups = computed(() => [
  { title: '工作区', pages: pages.slice(0, 6) },
  { title: '项目', pages: [] },
  ...(admin.value ? [{ title: '系统管理', pages: pages.slice(6) }] : []),
])
const themeLabel = computed(
  () => ({ auto: '跟随系统，切换到浅色', light: '浅色，切换到深色', dark: '深色，切换到跟随系统' })[ui.theme],
)
const folded = ref<Record<string, boolean>>({})
for (const { title } of groups.value) folded.value[title] = localStorage.getItem('fold:' + title) === 'true'
function toggle(title: string) {
  folded.value[title] = !folded.value[title]
  localStorage.setItem('fold:' + title, String(folded.value[title]))
}
function onChange(event: Event) {
  const select = event.target as HTMLSelectElement
  choose(select.value)
  select.value = projects.currentProjectId
}
function choose(id: string) {
  emit('choose', projects.projects.find((p) => String(p.projectId) === String(id))?.projectId ?? '')
}
</script>
