import { MutationCache, QueryCache, QueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { isApiError } from '@/shared/api/types'
import { useAuthStore } from '@/shared/auth/authStore'

/**
 * 전역 에러 처리 정책
 *  - Query 실패: 화면이 자체적으로 빈 상태/에러 표시 + 백그라운드 재조회 실패만 토스트
 *  - Mutation 실패: 필드 검증 오류(fieldErrors)는 폼이 처리, 그 외는 토스트 (traceId 포함)
 *  - 401 은 axios 인터셉터가 refresh 처리 → 여기까지 오면 로그인 만료
 */
export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      refetchOnWindowFocus: false,
      retry: (failureCount, error) => {
        // 4xx 는 재시도해도 같은 결과
        if (isApiError(error) && error.status >= 400 && error.status < 500) return false
        return failureCount < 2
      },
    },
  },
  queryCache: new QueryCache({
    onError: (error, query) => {
      if (query.state.data !== undefined) {
        toast.error(isApiError(error) ? error.displayMessage : '데이터를 새로고침하지 못했습니다.')
      }
    },
  }),
  mutationCache: new MutationCache({
    onError: (error) => {
      if (isApiError(error)) {
        if (error.fieldErrors.length > 0 || error.status === 401) return
        toast.error(error.displayMessage)
      } else {
        toast.error('요청 처리 중 오류가 발생했습니다.')
      }
    },
  }),
})

/**
 * 로그아웃 · refresh 실패 · 다른 사용자로 로그인 → 이전 사용자의 조회 캐시를 비운다.
 * 같은 탭의 다음 사용자가 staleTime 동안 남은 응답(개인정보 포함)을 보지 않게 한다.
 */
useAuthStore.subscribe((state, prev) => {
  if (prev.user && state.user?.id !== prev.user.id) {
    queryClient.clear()
  }
})
