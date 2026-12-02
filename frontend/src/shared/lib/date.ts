import dayjs from 'dayjs'
import 'dayjs/locale/ko'

dayjs.locale('ko')

/** 서버는 KST LocalDateTime(ISO, offset 없음)으로 내려준다 → 그대로 파싱해 표시 */
export function formatDateTime(value?: string | null): string {
  return value ? dayjs(value).format('YYYY-MM-DD HH:mm') : '-'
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

export { dayjs }
