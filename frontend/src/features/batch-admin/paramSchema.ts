import { z } from 'zod'
import type { BatchParam } from './types'

/*
 * 배치 입력값 선언으로 만드는 폼 검증. 규칙·문구는 백엔드 BatchParams 와 같다 (서버가 최종 검사).
 * 폼 값은 모두 문자열이고, 빈 값은 "값 없음" (기본값이 있으면 서버가 기본값을 쓴다).
 */
const MAX_STRING_LENGTH = 200
const LONG_MIN = -(2n ** 63n)
const LONG_MAX = 2n ** 63n - 1n

function rangeMessage(min: number | null, max: number | null): string {
  if (min != null && max != null) return `${min}~${max} 사이여야 합니다.`
  return min != null ? `${min} 이상이어야 합니다.` : `${max} 이하여야 합니다.`
}

function isValidDate(value: string): boolean {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false
  const date = new Date(`${value}T00:00:00Z`)
  return !Number.isNaN(date.getTime()) && date.toISOString().slice(0, 10) === value
}

/** 한 입력값의 오류 문구 (없으면 undefined) */
export function paramError(param: BatchParam, raw: string): string | undefined {
  const value = raw.trim()
  if (value === '') {
    return param.required && param.defaultValue == null ? '필수 값입니다.' : undefined
  }
  switch (param.type) {
    case 'STRING':
      return value.length > MAX_STRING_LENGTH ? `${MAX_STRING_LENGTH}자 이하여야 합니다.` : undefined
    case 'DATE':
      return isValidDate(value) ? undefined : '날짜 형식(yyyy-MM-dd)이 아닙니다.'
    case 'LONG': {
      if (!/^[+-]?\d+$/.test(value)) return '정수를 입력하세요.'
      const n = BigInt(value)
      if (n < LONG_MIN || n > LONG_MAX) return '정수를 입력하세요.'
      const belowMin = param.min != null && n < BigInt(param.min)
      const aboveMax = param.max != null && n > BigInt(param.max)
      return belowMin || aboveMax ? rangeMessage(param.min, param.max) : undefined
    }
  }
}

export function buildParamSchema(params: BatchParam[]) {
  const shape: Record<string, z.ZodString> = {}
  for (const param of params) {
    shape[param.name] = z.string().superRefine((value, ctx) => {
      const message = paramError(param, value)
      if (message) ctx.addIssue({ code: 'custom', message })
    })
  }
  return z.object(shape)
}

/** 폼 초기값 - 이전 실행 값(from)이 있으면 선언된 이름만 가져오고, 없으면 기본값 */
export function initialValues(params: BatchParam[], from?: Record<string, string>): Record<string, string> {
  return Object.fromEntries(params.map((p) => [p.name, from?.[p.name] ?? p.defaultValue ?? '']))
}

/** 요청 query params - 빈 값은 보내지 않는다 (서버가 기본값 사용), 앞뒤 공백 제거 */
export function toQueryParams(values: Record<string, string>): Record<string, string> {
  return Object.fromEntries(
    Object.entries(values)
      .map(([k, v]) => [k, v.trim()] as const)
      .filter(([, v]) => v !== ''),
  )
}
