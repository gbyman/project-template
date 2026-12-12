import dayjs from 'dayjs'
import 'dayjs/locale/ko'
import { cleanParams } from './utils'

dayjs.locale('ko')

/** 서버는 KST LocalDateTime(ISO, offset 없음)으로 내려준다 → 그대로 파싱해 표시 */
export function formatDateTime(value?: string | null): string {
  return value ? dayjs(value).format('YYYY-MM-DD HH:mm') : '-'
}

/** 감사 기록처럼 초까지 필요한 곳 */
export function formatDateTimeSeconds(value?: string | null): string {
  return value ? dayjs(value).format('YYYY-MM-DD HH:mm:ss') : '-'
}

export function formatDate(value?: string | null): string {
  return value ? dayjs(value).format('YYYY-MM-DD') : '-'
}

const KST_OFFSET_MINUTES = 9 * 60

/** 지금의 KST 벽시계 시각 - 서버 날짜(KST)와 맞추기 위해 브라우저 시간대와 상관없이 KST 로 계산한다 */
function nowInKst() {
  const now = new Date()
  return dayjs(now.getTime() + (now.getTimezoneOffset() + KST_OFFSET_MINUTES) * 60_000)
}

/** yyyy-MM-dd 형식이면서 실제로 있는 날짜인지 (2026-02-30 은 false) - URL 값·배치 입력값 검사가 같이 쓴다 */
export function isValidDate(value: string): boolean {
  return /^\d{4}-\d{2}-\d{2}$/.test(value) && dayjs(value).format('YYYY-MM-DD') === value
}

/** <input type="date"> 기본값 등 (KST 오늘) */
export function today(): string {
  return nowInKst().format('YYYY-MM-DD')
}

export function daysAgo(days: number): string {
  return nowInKst().subtract(days, 'day').format('YYYY-MM-DD')
}

export function monthsAgo(months: number): string {
  return nowInKst().subtract(months, 'month').format('YYYY-MM-DD')
}

export interface DateRangePreset {
  label: string
  range: () => { from: string; to: string }
}

/** 기간 검색용 빠른 선택 프리셋 */
export const DEFAULT_DATE_PRESETS: readonly DateRangePreset[] = [
  { label: '오늘', range: () => ({ from: today(), to: today() }) },
  { label: '7일', range: () => ({ from: daysAgo(6), to: today() }) },
  { label: '1개월', range: () => ({ from: monthsAgo(1), to: today() }) },
  { label: '3개월', range: () => ({ from: monthsAgo(3), to: today() }) },
]

/** 시작일·종료일이 모두 있을 때 순서 검증 (백엔드 @ValidDateRange 와 짝) */
export function dateRangeError(from?: string, to?: string): string | undefined {
  if (from && to && from > to) {
    return '종료일은 시작일보다 같거나 뒤여야 합니다.'
  }
  return undefined
}

/** 서버 KST LocalDateTime 부터 지금까지 지난 분 - 브라우저 시간대와 상관없다 */
export function minutesSince(serverDateTime: string): number {
  return Math.floor((Date.now() - Date.parse(`${serverDateTime}+09:00`)) / 60_000)
}

/** 기간 검색 [from, to] 의 끝 날짜 → 백엔드 규칙 [from, toExclusive) 의 toExclusive (다음 날). 비어 있으면 undefined */
export function toExclusiveDate(to?: string | null): string | undefined {
  return to ? dayjs(to).add(1, 'day').format('YYYY-MM-DD') : undefined
}

/**
 * 기간 검색 조건 → query string. 화면의 끝 날짜(to, 포함)를 다음 날 toExclusive 로 바꾸고 빈 값은 뺀다.
 * 백엔드 DateRangeCondition [from, toExclusive) 과 짝. 예: rangeParams({ ...search, ...page })
 */
export function rangeParams<T extends { to?: string }>({ to, ...rest }: T) {
  return cleanParams({ ...rest, toExclusive: toExclusiveDate(to) })
}

export { dayjs }
