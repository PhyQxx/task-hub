<template>
  <div class="swimlane-view">
    <Teleport to="#tools">
      <FilterSelect v-model="viewDate" label="日期范围" size="small" class="date-select">
        <el-option label="近两周" :value="14" />
        <el-option label="近一个月" :value="30" />
        <el-option label="近三个月" :value="90" />
      </FilterSelect>
    </Teleport>

    <div v-loading="taskStore.loading" class="swimlane-board">
      <div class="time-scale">
        <div class="lane-label-spacer">
          团队成员
        </div>
        <div class="time-ticks">
          <span
            v-for="tick in timeTicks"
            :key="tick.date"
            class="tick"
            :class="{ isToday: tick.isToday }"
            :style="{ width: `${tickWidth}px` }"
          >
            {{ tick.label }}
          </span>
        </div>
      </div>

      <div
        v-for="lane in swimLanes"
        :key="lane.memberId"
        class="swimlane-row"
        :style="{ height: lane.tasks.length * 40 + 16 + 'px' }"
      >
        <div class="lane-label">
          <el-avatar :size="24" class="member-av">
            {{ lane.memberName?.slice(0, 1) }}
          </el-avatar>
          <span class="lane-name">{{ lane.memberName || '未分配' }}</span>
        </div>

        <div class="lane-timeline" :style="{ width: totalTicksWidth + 'px' }">
          <div class="timeline-grid" :style="{ width: `${totalTicksWidth}px` }">
            <span
              v-for="tick in timeTicks"
              :key="tick.date"
              class="grid-cell"
              :class="{ isToday: tick.isToday, isWeekend: tick.isWeekend }"
              :style="{ width: `${tickWidth}px` }"
            />
          </div>

          <button
            v-for="(task, index) in lane.tasks"
            :key="task.id"
            :aria-pressed="selected === String(task.taskId || task.id)"
            :data-task="String(task.taskId || task.id)"
            :title="task.title"
            class="task-bar"
            :class="[`status-${task.status.toLowerCase()}`]"
            :style="getTaskBarStyle(task, index)"
            @click="openTask(task)"
          >
            <div class="task-bar-content">
              <span class="task-bar-title">{{ task.title }}</span>
              <span class="task-bar-progress" :style="{ width: `${task.progress}%` }" />
            </div>
          </button>
        </div>
      </div>

      <div v-if="!taskStore.loading && !swimLanes.length" class="empty-state">
        <span class="empty-icon"><HubIcon name="swimlane" :size="32" /></span>
        <p>当前时间范围内没有已排期任务</p>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import FilterSelect from '@/components/FilterSelect.vue'
import { ref, computed } from 'vue'
import { useTaskStore, useMemberStore } from '@/stores'
import type { Task } from '@/types'
import dayjs from 'dayjs'
import { openDetail, selected } from '@/composables/useTaskSelection'

const taskStore = useTaskStore()
const memberStore = useMemberStore()

const viewDate = ref(30)
const tickWidth = 98

const timeTicks = computed(() => {
  const ticks = []
  const start = dayjs().subtract(2, 'day').startOf('day')
  for (let i = 0; i < viewDate.value + 5; i++) {
    const d = start.add(i, 'day')
    const weekMap = ['日', '一', '二', '三', '四', '五', '六']
    ticks.push({
      date: d.format('YYYY-MM-DD'),
      label: `${d.month() + 1}/${d.date()} ${weekMap[d.day()]}`,
      isToday: d.isSame(dayjs(), 'day'),
      isWeekend: d.day() === 0 || d.day() === 6,
    })
  }
  return ticks
})

const totalTicksWidth = computed(() => timeTicks.value.length * tickWidth)

const swimLanes = computed(() => {
  const members = memberStore.members
  const tasks = taskStore.tasks.filter(
    (task) =>
      task.startDate &&
      task.endDate &&
      task.startDate <= timeTicks.value.at(-1)!.date &&
      task.endDate >= timeTicks.value[0].date,
  )
  const lanes = members.map((m) => ({
    memberId: m.memberId,
    memberName: m.nickname,
    tasks: tasks.filter((t) => t.assigneeId === m.memberId),
  }))
  const unassigned = tasks.filter((t) => !t.assigneeId)
  if (unassigned.length) {
    lanes.push({ memberId: 'unassigned', memberName: '未分配', tasks: unassigned })
  }
  return lanes.filter((l) => l.tasks.length > 0)
})

function getTaskBarStyle(task: Task, index: number) {
  if (!task.startDate || !task.endDate) return { display: 'none' }
  const start = dayjs().subtract(2, 'day').startOf('day')
  const taskStart = dayjs(task.startDate).startOf('day')
  const taskEnd = dayjs(task.endDate).startOf('day')
  const offset = Math.max(0, taskStart.diff(start, 'day'))
  const duration = Math.min(timeTicks.value.length, taskEnd.diff(start, 'day') + 1) - offset
  if (duration <= 0) return { display: 'none' }
  return {
    top: 10 + index * 40 + 'px',
    left: `${offset * tickWidth + 8}px`,
    width: `${duration * tickWidth - 16}px`,
  }
}

function openTask(task: Task) {
  openDetail(String(task.taskId || task.id))
}
</script>
