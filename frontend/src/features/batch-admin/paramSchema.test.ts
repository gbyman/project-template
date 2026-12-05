import { describe, expect, it } from 'vitest'
import { buildParamSchema, initialValues } from './paramSchema'
import type { BatchParam } from './types'

const days: BatchParam = {
  name: 'days', label: '보관 기간', description: '', type: 'LONG', required: false, defaultValue: '365', min: 1, max: 3650,
}
const baseDate: BatchParam = {
  name: 'baseDate', label: '기준일', description: '', type: 'DATE', required: false, defaultValue: null, min: null, max: null,
}
const memo: BatchParam = {
  name: 'memo', label: '메모', description: '', type: 'STRING', required: false, defaultValue: null, min: null, max: null,
}
const SPECS = [days, baseDate, memo]

function firstError(params: BatchParam[], values: Record<string, string>) {
  const result = buildParamSchema(params).safeParse(values)
  return result.success ? undefined : { field: String(result.error.issues[0].path[0]), message: result.error.issues[0].message }
}

/** 백엔드 BatchParamsTest 와 같은 표 */
describe('buildParamSchema', () => {
  it.each([
    ['days', 'abc', '정수를 입력하세요.'],
    ['days', '99999999999999999999', '정수를 입력하세요.'],
    ['days', '1.5', '정수를 입력하세요.'],
    ['days', '0', '1~3650 사이여야 합니다.'],
    ['days', '3651', '1~3650 사이여야 합니다.'],
    ['baseDate', '2026-13-01', '날짜 형식(yyyy-MM-dd)이 아닙니다.'],
    ['baseDate', '2026-02-30', '날짜 형식(yyyy-MM-dd)이 아닙니다.'],
    ['baseDate', '20261201', '날짜 형식(yyyy-MM-dd)이 아닙니다.'],
    ['memo', 'x'.repeat(201), '200자 이하여야 합니다.'],
  ])('%s=%s → %s', (field, value, message) => {
    expect(firstError(SPECS, { days: '365', baseDate: '', memo: '', [field]: value })).toEqual({ field, message })
  })

  it('accepts valid values and blanks for optional or defaulted inputs', () => {
    expect(firstError(SPECS, { days: ' 30 ', baseDate: '2026-12-01', memo: 'x'.repeat(200) })).toBeUndefined()
    expect(firstError(SPECS, { days: '', baseDate: '', memo: '  ' })).toBeUndefined()
  })

  it('requires inputs without a default', () => {
    const required: BatchParam = { ...days, name: 'count', required: true, defaultValue: null, min: null, max: null }
    expect(firstError([required], { count: ' ' })).toEqual({ field: 'count', message: '필수 값입니다.' })
    expect(firstError([{ ...baseDate, required: true }], { baseDate: '' })).toEqual({ field: 'baseDate', message: '필수 값입니다.' })
  })

  it('uses min-only and max-only messages', () => {
    expect(firstError([{ ...days, min: 5, max: null }], { days: '4' })?.message).toBe('5 이상이어야 합니다.')
    expect(firstError([{ ...days, min: null, max: 9 }], { days: '10' })?.message).toBe('9 이하여야 합니다.')
  })
})

describe('initialValues', () => {
  it('starts from defaults', () => {
    expect(initialValues(SPECS)).toEqual({ days: '365', baseDate: '', memo: '' })
  })

  it('takes declared values from a previous execution and ignores the rest', () => {
    expect(initialValues(SPECS, { days: '30', requestedBy: 'admin', requestedAt: '2026-12-05T10:00:00', other: 'x' }))
      .toEqual({ days: '30', baseDate: '', memo: '' })
  })
})
