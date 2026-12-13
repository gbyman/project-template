import { describe, expect, it } from 'vitest'
import { formatCurrency, formatFileSize, formatNumber } from './format'

describe('formatFileSize', () => {
  it('formats bytes through gigabytes', () => {
    expect(formatFileSize(0)).toBe('0 B')
    expect(formatFileSize(512)).toBe('512 B')
    expect(formatFileSize(1024)).toBe('1 KB')
    expect(formatFileSize(1536)).toBe('1.5 KB')
    expect(formatFileSize(1024 * 1024)).toBe('1 MB')
    expect(formatFileSize(2.5 * 1024 * 1024 * 1024)).toBe('2.5 GB')
  })

  /** 반올림하면 1024 가 되는 값은 다음 단위로 (1024 KB 가 아니라 1 MB) */
  it('promotes values that round up to the next unit', () => {
    expect(formatFileSize(1_048_575)).toBe('1 MB')
    expect(formatFileSize(1024 * 1023.96)).toBe('1 MB')
  })

  it('returns dash for nullish or invalid numbers', () => {
    expect(formatFileSize(null)).toBe('-')
    expect(formatFileSize(undefined)).toBe('-')
    expect(formatFileSize(-1)).toBe('-')
    expect(formatFileSize(Number.NaN)).toBe('-')
  })
})

describe('formatCurrency', () => {
  it('formats KRW and custom units', () => {
    expect(formatCurrency(1250000)).toBe('1,250,000원')
    expect(formatCurrency(0)).toBe('0원')
    expect(formatCurrency(-3000)).toBe('-3,000원')
    expect(formatCurrency(500, '건')).toBe('500건')
  })

  it('returns dash for nullish or invalid numbers', () => {
    expect(formatCurrency(null)).toBe('-')
    expect(formatCurrency(undefined)).toBe('-')
    expect(formatCurrency(Number.POSITIVE_INFINITY)).toBe('-')
  })
})

describe('formatNumber', () => {
  it('uses Korean grouping and handles empty', () => {
    expect(formatNumber(1234567)).toBe('1,234,567')
    expect(formatNumber(0)).toBe('0')
    expect(formatNumber(null)).toBe('-')
    expect(formatNumber(undefined)).toBe('-')
  })
})
