import { act, renderHook } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { useDebounce } from '@/shared/hooks/useDebounce'
import { toSorting, withSorting } from '@/shared/components/data-table/sorting'
import { daysAgo, formatDate, formatDateTime, formatDateTimeSeconds, toExclusiveDate, today } from './date'
import { cleanParams, cn, formatNumber, newTraceId } from './utils'

describe('utils', () => {
  it('newTraceId matches backend TraceIdFilter rule and is unique', () => {
    const ids = new Set(Array.from({ length: 100 }, newTraceId))
    expect(ids.size).toBe(100)
    for (const id of ids) expect(id).toMatch(/^[a-zA-Z0-9]{16}$/)
  })

  it('formatNumber uses Korean grouping and handles empty', () => {
    expect(formatNumber(1234567)).toBe('1,234,567')
    expect(formatNumber(0)).toBe('0')
    expect(formatNumber(null)).toBe('-')
    expect(formatNumber(undefined)).toBe('-')
  })

  it('cn resolves conflicting tailwind classes (last wins)', () => {
    expect(cn('px-2 text-sm', { hidden: false }, 'px-4')).toBe('text-sm px-4')
  })
})

describe('date', () => {
  afterEach(() => vi.useRealTimers())

  it('formats server LocalDateTime without timezone shift', () => {
    expect(formatDateTime('2026-03-05T09:07:00')).toBe('2026-03-05 09:07')
    expect(formatDate('2026-03-05T23:59:59')).toBe('2026-03-05')
  })

  it('shows dash for empty values', () => {
    expect(formatDateTime(null)).toBe('-')
    expect(formatDate(undefined)).toBe('-')
    expect(formatDate('')).toBe('-')
  })

  it('today / daysAgo cross month boundaries', () => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(2026, 2, 1, 10, 0)) // 2026-03-01
    expect(today()).toBe('2026-03-01')
    expect(daysAgo(1)).toBe('2026-02-28')
    expect(daysAgo(30)).toBe('2026-01-30')
  })
})

describe('useDebounce', () => {
  afterEach(() => vi.useRealTimers())

  it('emits only the last value after the delay', () => {
    vi.useFakeTimers()
    const { result, rerender } = renderHook(({ v }) => useDebounce(v, 300), { initialProps: { v: 'a' } })

    rerender({ v: 'ab' })
    act(() => vi.advanceTimersByTime(200))
    rerender({ v: 'abc' })
    act(() => vi.advanceTimersByTime(200))
    expect(result.current).toBe('a') // 입력 중에는 이전 값 유지

    act(() => vi.advanceTimersByTime(100))
    expect(result.current).toBe('abc')
  })
})

describe('shared query helpers', () => {
  it('cleanParams drops empty string and nullish but keeps false and 0', () => {
    expect(cleanParams({ a: '', b: undefined, c: null, d: false, e: 0, f: 'x' })).toEqual({ d: false, e: 0, f: 'x' })
  })

  it('toExclusiveDate turns an inclusive end date into the next day', () => {
    expect(toExclusiveDate('2026-12-31')).toBe('2027-01-01')
    expect(toExclusiveDate('')).toBeUndefined()
    expect(toExclusiveDate(undefined)).toBeUndefined()
  })

  it('formatDateTimeSeconds keeps seconds', () => {
    expect(formatDateTimeSeconds('2026-03-05T09:07:08.123456')).toBe('2026-03-05 09:07:08')
    expect(formatDateTimeSeconds(null)).toBe('-')
  })

  it('toSorting / withSorting map DataTable sorting to server page params', () => {
    const page = { page: 3, size: 20, sort: 'createdAt', direction: 'DESC' as const }
    expect(toSorting(page)).toEqual([{ id: 'createdAt', desc: true }])
    expect(toSorting({ page: 0, size: 20 })).toEqual([])
    expect(withSorting(page, [{ id: 'title', desc: false }], 'createdAt')).toEqual({
      page: 0,
      size: 20,
      sort: 'title',
      direction: 'ASC',
    })
    expect(withSorting(page, [], 'createdAt')).toEqual({ page: 0, size: 20, sort: 'createdAt', direction: 'DESC' })
  })
})
