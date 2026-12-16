import dayjs from 'dayjs'

/**
 * 格式化甘特图任务名下方的紧凑日期副行：
 * - 同一年内显示 `MM-DD – MM-DD · N 天`
 * - 跨年时补全年份显示 `YYYY-MM-DD – YYYY-MM-DD · N 天`
 */
export function formatGanttSubrow(
  start: Date | string | number,
  end: Date | string | number | undefined,
  duration: number,
): string {
  const s = dayjs(start)
  const rawEnd = end != null ? dayjs(end) : s
  const e = rawEnd.isValid() ? rawEnd : s
  const fmt = s.year() === e.year() ? 'MM-DD' : 'YYYY-MM-DD'
  const days = Number(duration) || 1
  return `${s.format(fmt)} – ${e.format(fmt)} · ${days} 天`
}
