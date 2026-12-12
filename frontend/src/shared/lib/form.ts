import type { FieldPath, FieldValues, UseFormSetError } from 'react-hook-form'
import { toast } from 'sonner'
import { isApiError } from '@/shared/api/types'

/**
 * 서버 필드 오류(Bean Validation·BusinessException(field))를 폼 칸에 표시한다. 그 외 오류 토스트는 전역 처리.
 * 전역 토스트는 fieldErrors 가 있으면 생략되므로, 폼에 없는 칸의 오류가 올 수 있으면 화면의 칸 이름(fields)을 넘긴다 -
 * 그 밖의 칸 오류는 토스트로 보인다 (안 그러면 아무 데도 표시되지 않는다).
 * <pre>catch (e) { applyFieldErrors(e, setError) }</pre>
 */
export function applyFieldErrors<T extends FieldValues>(
  error: unknown,
  setError: UseFormSetError<T>,
  fields?: readonly string[],
): void {
  if (!isApiError(error)) return
  const hidden = fields ? error.fieldErrors.filter((fe) => !fields.includes(fe.field)) : []
  error.fieldErrors
    .filter((fe) => !hidden.includes(fe))
    .forEach((fe) => setError(fe.field as FieldPath<T>, { message: fe.reason }))
  if (hidden.length > 0) {
    toast.error(`${error.displayMessage} (${hidden.map((fe) => `${fe.field}: ${fe.reason}`).join(', ')})`)
  }
}

/** 에러 토스트·화면 문구 - ApiError 면 서버 메시지(+ traceId), 아니면 fallback */
export function errorMessage(error: unknown, fallback: string): string {
  return isApiError(error) ? error.displayMessage : fallback
}
