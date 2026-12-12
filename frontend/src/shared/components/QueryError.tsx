import { errorMessage } from '@/shared/lib/form'
import { cn } from '@/shared/lib/utils'

interface Props {
  error: unknown
  /** ApiError 가 아닐 때 보일 문구 */
  fallback?: string
  className?: string
}

/**
 * 조회 실패 표시. 첫 조회 실패는 전역 토스트가 없으므로(queryClient) 화면이 직접 보여야 한다 -
 * 안 그러면 실패가 "데이터 없음"처럼 보인다.
 */
export function QueryError({ error, fallback = '데이터를 불러오지 못했습니다.', className }: Props) {
  return (
    <p role="alert" className={cn('text-sm text-destructive', className)}>
      {errorMessage(error, fallback)}
    </p>
  )
}
