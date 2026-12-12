import { describe, expect, it } from 'vitest'
import { formatCurrency, formatFileSize, formatPhone } from './format'

describe('formatFileSize', () => {
  it('formats bytes through gigabytes', () => {
    expect(formatFileSize(0)).toBe('0 B')
    expect(formatFileSize(512)).toBe('512 B')
    expect(formatFileSize(1024)).toBe('1 KB')
    expect(formatFileSize(1536)).toBe('1.5 KB')
    expect(formatFileSize(1024 * 1024)).toBe('1 MB')
    expect(formatFileSize(2.5 * 1024 * 1024 * 1024)).toBe('2.5 GB')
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

describe('formatPhone', () => {
  it('formats mobile, Seoul landline, regional landline, and representative numbers', () => {
    expect(formatPhone('01012345678')).toBe('010-1234-5678')
    expect(formatPhone('010-123-4567')).toBe('010-123-4567')
    expect(formatPhone('021234567')).toBe('02-123-4567')
    expect(formatPhone('0212345678')).toBe('02-1234-5678')
    expect(formatPhone('0311234567')).toBe('031-123-4567')
    expect(formatPhone('03112345678')).toBe('031-1234-5678')
    expect(formatPhone('15881234')).toBe('1588-1234')
  })

  it('preserves unrecognized formats and returns dash for empty input', () => {
    expect(formatPhone('')).toBe('-')
    expect(formatPhone(null)).toBe('-')
    expect(formatPhone('1234')).toBe('1234')
  })
})
