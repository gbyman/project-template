import { afterEach, describe, expect, it, vi } from 'vitest'
import { toSorting, withSorting } from '@/shared/components/data-table/sorting'
import { withTimeZone } from '@/test/node'
import {
  daysAgo,
  formatDate,
  formatDateTime,
  formatDateTimeSeconds,
  isValidDate,
  minutesSince,
  toExclusiveDate,
  today,
} from './date'
import { formatCurrency, formatFileSize, formatNumber } from './format'
import { cleanParams, cn, newTraceId } from './utils'

describe('utils', () => {
  it('newTraceId works without crypto.randomUUID (plain HTTP intranet host)', () => {
    // randomUUID 는 HTTPS·localhost(secure context)에만 있다 - http://10.0.0.5 같은 사내망 주소에서는 undefined
    const real = globalThis.crypto
    vi.stubGlobal('crypto', { getRandomValues: real.getRandomValues.bind(real) })
    try {
      const ids = new Set(Array.from({ length: 50 }, newTraceId))
      expect(ids.size).toBe(50)
      ids.forEach((id) => expect(id).toMatch(/^[a-zA-Z0-9]{16}$/))
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('newTraceId matches backend TraceIdFilter rule and is unique', () => {
    const ids = new Set(Array.from({ length: 100 }, newTraceId))
    expect(ids.size).toBe(100)
    for (const id of ids) expect(id).toMatch(/^[a-zA-Z0-9]{16}$/)
  })

  it('cn resolves conflicting tailwind classes (last wins)', () => {
    expect(cn('px-2 text-sm', { hidden: false }, 'px-4')).toBe('text-sm px-4')
  })
})

describe('date', () => {
  afterEach(() => vi.useRealTimers())

  it.each([
    ['2026-12-01', true],
    ['2024-02-29', true],
    ['2026-02-30', false],
    ['2026-13-01', false],
    ['2026-1-01', false],
    ['abc', false],
    ['', false],
  ])('isValidDate(%s) → %s', (value, expected) => {
    expect(isValidDate(value)).toBe(expected)
  })

  it('minutesSince reads server KST time correctly from a browser in another time zone', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-05T01:10:00Z')) // = KST 10:10
    withTimeZone('UTC', () => expect(minutesSince('2026-12-05T10:00:04')).toBe(9))
    withTimeZone('America/Los_Angeles', () => expect(minutesSince('2026-12-05T10:00:04.123456')).toBe(9))
  })

  it('today and daysAgo follow KST, not the browser time zone', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-05T16:30:00Z')) // KST 12-06 01:30, LA 12-05 08:30
    withTimeZone('America/Los_Angeles', () => {
      expect(today()).toBe('2026-12-06')
      expect(daysAgo(1)).toBe('2026-12-05')
    })
  })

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

describe('format', () => {
  it('formatFileSize formats bytes through gigabytes and handles invalid values', () => {
    expect(formatFileSize(0)).toBe('0 B')
    expect(formatFileSize(512)).toBe('512 B')
    expect(formatFileSize(1024)).toBe('1 KB')
    expect(formatFileSize(1536)).toBe('1.5 KB')
    expect(formatFileSize(1024 * 1024)).toBe('1 MB')
    expect(formatFileSize(2.5 * 1024 * 1024 * 1024)).toBe('2.5 GB')
    // 반올림하면 1024 가 되는 값은 다음 단위로 (1024 KB 가 아니라 1 MB)
    expect(formatFileSize(1_048_575)).toBe('1 MB')
    expect(formatFileSize(1024 * 1023.96)).toBe('1 MB')
    expect(formatFileSize(null)).toBe('-')
    expect(formatFileSize(undefined)).toBe('-')
    expect(formatFileSize(-1)).toBe('-')
    expect(formatFileSize(Number.NaN)).toBe('-')
  })

  it('formatCurrency formats KRW, custom units, and invalid values', () => {
    expect(formatCurrency(1250000)).toBe('1,250,000원')
    expect(formatCurrency(0)).toBe('0원')
    expect(formatCurrency(-3000)).toBe('-3,000원')
    expect(formatCurrency(500, '건')).toBe('500건')
    expect(formatCurrency(null)).toBe('-')
    expect(formatCurrency(undefined)).toBe('-')
    expect(formatCurrency(Number.POSITIVE_INFINITY)).toBe('-')
  })

  it('formatNumber uses Korean grouping and handles empty', () => {
    expect(formatNumber(1234567)).toBe('1,234,567')
    expect(formatNumber(0)).toBe('0')
    expect(formatNumber(null)).toBe('-')
    expect(formatNumber(undefined)).toBe('-')
  })
})
