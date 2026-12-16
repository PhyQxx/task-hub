import { describe, expect, it } from 'vitest'
import { formatGanttSubrow } from '../ganttDate'

describe('formatGanttSubrow', () => {
  it('同一年内仅显示月日与天数', () => {
    const start = new Date('2026-12-10T00:00:00')
    const end = new Date('2026-12-13T00:00:00')
    expect(formatGanttSubrow(start, end, 3)).toBe('12-10 – 12-13 · 3 天')
  })

  it('跨年任务补全起止年份', () => {
    const start = new Date('2026-12-28T00:00:00')
    const end = new Date('2027-01-03T00:00:00')
    expect(formatGanttSubrow(start, end, 7)).toBe('2026-12-28 – 2027-01-03 · 7 天')
  })

  it('支持跨多年与字符串日期', () => {
    expect(formatGanttSubrow('2025-11-01', '2027-02-15', 471)).toBe('2025-11-01 – 2027-02-15 · 471 天')
  })

  it('缺少结束日期或无效天数时安全回退', () => {
    expect(formatGanttSubrow('2026-06-01', undefined, 0)).toBe('06-01 – 06-01 · 1 天')
    expect(formatGanttSubrow('2026-06-01', new Date('invalid'), Number.NaN)).toBe('06-01 – 06-01 · 1 天')
  })
})
