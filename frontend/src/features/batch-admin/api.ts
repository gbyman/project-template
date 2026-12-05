import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from '@/shared/api/client'
import type { PageParams, PageResponse } from '@/shared/api/types'
import { dayjs } from '@/shared/lib/date'
import { toQueryParams } from './paramSchema'
import {
  isRunning,
  type BatchExecutionDetail,
  type BatchExecutionRow,
  type BatchExecutionSearch,
  type BatchJobInfo,
} from './types'

/** 배치 관리 (ADMIN) - 실행·정리 후 배치 목록과 이력을 다시 읽는다 */
export const batchAdminKeys = {
  all: ['admin-batch'] as const,
  jobs: () => [...batchAdminKeys.all, 'jobs'] as const,
  jobNames: () => [...batchAdminKeys.all, 'job-names'] as const,
  executions: (search: BatchExecutionSearch, page: PageParams) => [...batchAdminKeys.all, 'executions', search, page] as const,
  execution: (id: number) => [...batchAdminKeys.all, 'execution', id] as const,
}

const BASE = '/api/admin/batch'
/** 실행 중인 배치가 있을 때 다시 읽는 간격 */
const RUNNING_REFETCH_MS = 5000

/** 빈 문자열·undefined 파라미터는 보내지 않는다 */
function clean<T extends object>(params: T): Partial<T> {
  return Object.fromEntries(Object.entries(params).filter(([, v]) => v !== '' && v != null)) as Partial<T>
}

export function useBatchJobs() {
  return useQuery({
    queryKey: batchAdminKeys.jobs(),
    queryFn: () => api.get<BatchJobInfo[]>(`${BASE}/jobs`),
    refetchInterval: (query) => (query.state.data?.some((j) => j.running) ? RUNNING_REFETCH_MS : false),
  })
}

export function useBatchJobNames() {
  return useQuery({
    queryKey: batchAdminKeys.jobNames(),
    queryFn: () => api.get<string[]>(`${BASE}/job-names`),
  })
}

/** 기간은 [from, to] 를 [from, to+1일) 로 보낸다 */
export function useBatchExecutions(search: BatchExecutionSearch, page: PageParams) {
  const { to, ...rest } = search
  const toExclusive = to ? dayjs(to).add(1, 'day').format('YYYY-MM-DD') : undefined
  return useQuery({
    queryKey: batchAdminKeys.executions(search, page),
    queryFn: () =>
      api.get<PageResponse<BatchExecutionRow>>(`${BASE}/executions`, {
        params: clean({ ...rest, toExclusive, page: page.page, size: page.size }),
      }),
    placeholderData: keepPreviousData,
    refetchInterval: (query) =>
      query.state.data?.content.some((r) => isRunning(r.status)) ? RUNNING_REFETCH_MS : false,
  })
}

export function useBatchExecution(id: number | null) {
  return useQuery({
    queryKey: batchAdminKeys.execution(id ?? 0),
    queryFn: () => api.get<BatchExecutionDetail>(`${BASE}/executions/${id}`),
    enabled: id != null,
    refetchInterval: (query) => (query.state.data && isRunning(query.state.data.execution.status) ? RUNNING_REFETCH_MS : false),
  })
}

function useBatchMutation<TVariables>(mutationFn: (variables: TVariables) => Promise<unknown>) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn,
    onSuccess: () => qc.invalidateQueries({ queryKey: batchAdminKeys.all }),
  })
}

/** 비동기 실행 (202) - 결과는 실행 이력에서 확인 */
export function useRunBatch() {
  return useBatchMutation(({ name, values }: { name: string; values: Record<string, string> }) =>
    api.post<void>(`${BASE}/${encodeURIComponent(name)}/async`, undefined, { params: toQueryParams(values) }),
  )
}

export function useRecoverExecution() {
  return useBatchMutation((id: number) => api.post<void>(`${BASE}/executions/${id}/recover`))
}
