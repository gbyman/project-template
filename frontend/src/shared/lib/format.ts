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
  const formatted = value >= 100 ? value.toFixed(0) : value.toFixed(1).replace(/\.0$/, '')
  return `${formatted} ${SIZE_UNITS[unit]}`
}

/** 금액을 한국 원화 표기(예: 15,000원)로 표시한다 */
export function formatCurrency(amount?: number | null, unit = '원'): string {
  if (amount == null || !Number.isFinite(amount)) return '-'
  return `${new Intl.NumberFormat('ko-KR').format(amount)}${unit}`
}

/**
 * 국내 전화번호에 하이픈을 넣어 표시한다 (휴대폰 010 · 서울 02 · 지역/인터넷전화 031/070 · 대표번호 1588).
 * 숫자가 부족하거나 인식할 수 없는 형식은 원문을 그대로 돌려준다.
 */
export function formatPhone(value?: string | null): string {
  if (!value) return '-'
  const digits = value.replace(/\D/g, '')
  if (digits.length === 8 && /^1[568]\d{6}$/.test(digits)) {
    return `${digits.slice(0, 4)}-${digits.slice(4)}`
  }
  if (digits.startsWith('02')) {
    if (digits.length === 9) return `${digits.slice(0, 2)}-${digits.slice(2, 5)}-${digits.slice(5)}`
    if (digits.length === 10) return `${digits.slice(0, 2)}-${digits.slice(2, 6)}-${digits.slice(6)}`
  }
  if (digits.length === 10) {
    return `${digits.slice(0, 3)}-${digits.slice(3, 6)}-${digits.slice(6)}`
  }
  if (digits.length === 11) {
    return `${digits.slice(0, 3)}-${digits.slice(3, 7)}-${digits.slice(7)}`
  }
  return value.trim() || '-'
}
