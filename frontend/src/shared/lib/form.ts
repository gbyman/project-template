import type { FieldPath, FieldValues, UseFormSetError } from 'react-hook-form'
import { isApiError } from '@/shared/api/types'

/**
 * 서버 필드 오류(Bean Validation·BusinessException(field))를 폼 칸에 표시한다. 그 외 오류 토스트는 전역 처리.
 * <pre>catch (e) { applyFieldErrors(e, setError) }</pre>
 */
export function applyFieldErrors<T extends FieldValues>(error: unknown, setError: UseFormSetError<T>): void {
  if (!isApiError(error)) return
  error.fieldErrors.forEach((fe) => setError(fe.field as FieldPath<T>, { message: fe.reason }))
}

/** 다운로드처럼 전역 mutation 에러 처리를 거치지 않는 곳의 실패 토스트 메시지 */
export function errorMessage(error: unknown, fallback: string): string {
  return isApiError(error) ? error.displayMessage : fallback
}
