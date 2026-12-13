/**
 * 한국 B2B/관리자 화면용 공통 표시 포맷터.
 * 빈 값(null · undefined · 빈 문자열)은 일관되게 '-' 를 돌려준다.
 */

const SIZE_UNITS = ['B', 'KB', 'MB', 'GB', 'TB'] as const

/** 바이트 수를 읽기 쉬운 단위(B · KB · MB · GB · TB)로 표시한다 */
export function formatFileSize(bytes?: number | null): string {
  if (bytes == null || !Number.isFinite(bytes) || bytes < 0) return '-'
  if (bytes < 1024) return `${Math.round(bytes)} B`
  let value = bytes
  let unit = 0
  while (value >= 1024 && unit < SIZE_UNITS.length - 1) {
    value /= 1024
    unit++
  }
  let formatted = value >= 100 ? value.toFixed(0) : value.toFixed(1).replace(/\.0$/, '')
  if (Number(formatted) >= 1024 && unit < SIZE_UNITS.length - 1) {
    // 1023.99 KB 처럼 반올림하면 1024 가 되는 값은 다음 단위로
    formatted = '1'
    unit++
  }
  return `${formatted} ${SIZE_UNITS[unit]}`
}

/** 숫자를 한국식 천 단위 구분(예: 1,234,567)으로 표시한다 */
export function formatNumber(value?: number | null): string {
  return value == null ? '-' : value.toLocaleString('ko-KR')
}

/** 금액을 한국 원화 표기(예: 15,000원)로 표시한다 */
export function formatCurrency(amount?: number | null, unit = '원'): string {
  if (amount == null || !Number.isFinite(amount)) return '-'
  return `${formatNumber(amount)}${unit}`
}
