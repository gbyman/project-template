import { toast } from 'sonner'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/types'
import { useAuthStore } from '@/shared/auth/authStore'
import { testAdmin, testUser } from '@/test/render'
import { queryClient } from './queryClient'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

const apiError = (status: number, extra: Partial<ConstructorParameters<typeof ApiError>[0]> = {}) =>
  new ApiError({ status, code: `E${status}`, message: `오류 ${status}`, traceId: 'trace-1', ...extra })

describe('queryClient retry policy', () => {
  const retry = queryClient.getDefaultOptions().queries!.retry as (count: number, error: unknown) => boolean

  it('does not retry 4xx', () => {
    expect(retry(0, apiError(400))).toBe(false)
    expect(retry(0, apiError(404))).toBe(false)
  })

  it('retries 5xx and network errors up to 2 times', () => {
    expect(retry(0, apiError(503))).toBe(true)
    expect(retry(1, apiError(0))).toBe(true)
    expect(retry(2, apiError(503))).toBe(false)
  })
})

describe('queryClient global error toast', () => {
  afterEach(() => {
    queryClient.clear()
    vi.mocked(toast.error).mockClear()
  })

  const runMutation = (error: unknown) =>
    queryClient
      .getMutationCache()
      .build(queryClient, { mutationFn: () => Promise.reject(error) })
      .execute(undefined)
      .catch(() => undefined)

  it('shows mutation error with inquiry code', async () => {
    await runMutation(apiError(409))
    expect(toast.error).toHaveBeenCalledWith('오류 409 (문의코드: trace-1)')
  })

  it('leaves field errors to the form', async () => {
    await runMutation(apiError(400, { fieldErrors: [{ field: 'title', reason: '필수' }] }))
    expect(toast.error).not.toHaveBeenCalled()
  })

  it('skips 401 (handled by login redirect)', async () => {
    await runMutation(apiError(401))
    expect(toast.error).not.toHaveBeenCalled()
  })

  it('shows generic message for non-ApiError', async () => {
    await runMutation(new Error('boom'))
    expect(toast.error).toHaveBeenCalledWith('요청 처리 중 오류가 발생했습니다.')
  })

  it('toasts query errors only on background refetch (data already shown)', async () => {
    const fetchFail = () =>
      queryClient
        .fetchQuery({ queryKey: ['k'], queryFn: () => Promise.reject(apiError(500)), retry: false, staleTime: 0 })
        .catch(() => undefined)

    await fetchFail()
    expect(toast.error).not.toHaveBeenCalled() // 첫 조회 실패는 화면이 에러 상태로 표시

    queryClient.setQueryData(['k'], 'cached')
    await fetchFail()
    expect(toast.error).toHaveBeenCalledWith('오류 500 (문의코드: trace-1)', expect.anything())
  })

  it('reuses one toast per query so polling failures do not pile up', async () => {
    const fetchFail = (key: string) =>
      queryClient
        .fetchQuery({ queryKey: [key], queryFn: () => Promise.reject(apiError(503)), retry: false, staleTime: 0 })
        .catch(() => undefined)
    queryClient.setQueryData(['poll'], 'cached')
    queryClient.setQueryData(['other'], 'cached')

    await fetchFail('poll')
    await fetchFail('poll')
    await fetchFail('other')

    const ids = vi.mocked(toast.error).mock.calls.map(([, options]) => (options as { id?: unknown } | undefined)?.id)
    expect(ids).toHaveLength(3)
    expect(ids[0]).toEqual(expect.stringMatching(/\S+/))
    expect(ids[1]).toBe(ids[0]) // sonner 는 같은 id 의 토스트를 새로 쌓지 않고 바꾼다
    expect(ids[2]).not.toBe(ids[0]) // 다른 쿼리 키는 별도 id 를 쓴다
  })
})

describe('queryClient on session change', () => {
  afterEach(() => queryClient.clear())

  it('drops cached data when the user logs out or another user logs in', () => {
    useAuthStore.getState().setSession('tok', testAdmin)
    queryClient.setQueryData(['users'], ['kim'])

    useAuthStore.getState().setSession('tok2', testAdmin)   // 같은 사용자 토큰 갱신 → 유지
    expect(queryClient.getQueryData(['users'])).toEqual(['kim'])

    useAuthStore.getState().clear()
    expect(queryClient.getQueryData(['users'])).toBeUndefined()

    useAuthStore.getState().setSession('tok', testAdmin)
    queryClient.setQueryData(['users'], ['kim'])
    useAuthStore.getState().setSession('tok3', testUser)
    expect(queryClient.getQueryData(['users'])).toBeUndefined()
  })
})
