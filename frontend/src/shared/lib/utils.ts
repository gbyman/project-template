import { type ClassValue, clsx } from 'clsx'
import { twMerge } from 'tailwind-merge'

/** Tailwind class 병합 (조건부 class + 충돌 해결) */
export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs))
}

/** 16자리 trace id (BE TraceIdFilter 규칙과 동일: 영숫자 8~64자) */
export function newTraceId(): string {
  return crypto.randomUUID().replaceAll('-', '').slice(0, 16)
}

export function formatNumber(value: number | null | undefined): string {
  return value == null ? '-' : value.toLocaleString('ko-KR')
}
