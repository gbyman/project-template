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

/** <input type="date"> 기본값 등 */
export function today(): string {
  return dayjs().format('YYYY-MM-DD')
}

export function daysAgo(days: number): string {
  return dayjs().subtract(days, 'day').format('YYYY-MM-DD')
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
