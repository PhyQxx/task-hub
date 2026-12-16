import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { ganttApi, projectApi, taskApi } from '@/api'
import { useGanttStore, useProjectStore, useTaskStore } from '@/stores'

vi.mock('@/api', () => ({
  projectApi: { list: vi.fn() },
  taskApi: { list: vi.fn(), listAll: vi.fn() },
  ganttApi: { getData: vi.fn() },
}))

const response = <T>(data: T) => ({ code: 0, message: 'success', data })
const project = (id: string) => ({
  id,
  projectId: id,
  name: id,
  status: 'ACTIVE' as const,
  createdAt: '',
  updatedAt: '',
})

describe('工作区切换和刷新', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.resetAllMocks()
  })

  it('刷新时保留所有项目，选中项目消失后回到可用项目', async () => {
    const store = useProjectStore()
    vi.mocked(projectApi.list).mockResolvedValue(response([project('A'), project('B')]))
    await store.fetchProjects()
    expect(store.currentProjectId).toBe('A')
    await store.selectProject('')
    await store.fetchProjects()
    expect(store.currentProjectId).toBe('')
    await store.selectProject('B')
    vi.mocked(projectApi.list).mockResolvedValue(response([project('A')]))
    await store.fetchProjects()
    expect(store.currentProjectId).toBe('A')
  })

  it('切到所有项目后忽略旧项目迟到的结果', async () => {
    const store = useTaskStore()
    let resolve!: (value: Awaited<ReturnType<typeof taskApi.list>>) => void
    vi.mocked(taskApi.list).mockReturnValueOnce(
      new Promise((done) => {
        resolve = done
      }),
    )
    const pending = store.fetchTasks('A')
    vi.mocked(taskApi.listAll).mockResolvedValue(response([{ taskId: 'B' }]))
    await store.fetchTasks('')
    resolve(response([{ taskId: 'A' }]))
    await pending
    expect(store.tasks[0].taskId).toBe('B')
    expect(store.loading).toBe(false)
  })

  it('刷新失败时保留原时间轴与筛选，重试后移除错误', async () => {
    const store = useGanttStore()
    store.setTaskFilter('mine')
    vi.mocked(ganttApi.getData).mockResolvedValue(response({ data: [{ id: 'A', assignee_name: '成员甲' }] }))
    await store.fetchGanttData('A')
    vi.mocked(ganttApi.getData).mockRejectedValueOnce(new Error())
    await store.fetchGanttData('A')
    expect(store.ganttData.tasks[0].assigneeName).toBe('成员甲')
    expect(store.error).toBeTruthy()
    expect(store.loading).toBe(false)
    await store.fetchGanttData('A')
    expect(store.error).toBe('')
    expect(store.taskFilter).toBe('mine')
  })
})
