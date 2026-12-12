import { type ClassValue, clsx } from 'clsx'
import { twMerge } from 'tailwind-merge'

/** Tailwind class 병합 (조건부 class + 충돌 해결) */
export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs))
}

/**
 * 16자리 trace id (BE TraceIdFilter 규칙과 동일: 영숫자 8~64자).
 * crypto.randomUUID 는 secure context(HTTPS·localhost)에만 있어 http 사내망 주소에서는 없다 → getRandomValues 사용
 */
export function newTraceId(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(8))
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
}

export function formatNumber(value: number | null | undefined): string {
  return value == null ? '-' : value.toLocaleString('ko-KR')
}

/** 빈 문자열·null·undefined 값은 보내지 않는다 (BE 가 "" 를 조건으로 인식하지 않도록. false·0 은 조건이므로 보낸다) */
export function cleanParams<T extends object>(params: T): Partial<T> {
  return Object.fromEntries(Object.entries(params).filter(([, v]) => v !== '' && v != null)) as Partial<T>
}
