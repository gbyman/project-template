import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from '@/shared/api/client'
import type { PageParams, PageResponse } from '@/shared/api/types'
import { dayjs } from '@/shared/lib/date'
import type { AuditLogRow, AuditLogSearch, AuditVerifyResult } from './types'

/** 감사 로그 (ADMIN) - 조회·무결성 확인도 감사 로그에 남으므로 확인 후 목록을 다시 읽는다 */
export const auditLogKeys = {
  all: ['admin-audit-logs'] as const,
  list: (search: AuditLogSearch, page: PageParams) => [...auditLogKeys.all, 'list', search, page] as const,
}

const BASE = '/api/admin/audit-logs'
/** 무결성 확인 최대 기간 (백엔드 AuditLogQueryService.MAX_VERIFY_DAYS) */
export const MAX_VERIFY_DAYS = 31

/** 빈 문자열·undefined 파라미터는 보내지 않는다 */
function clean<T extends object>(params: T): Partial<T> {
  return Object.fromEntries(Object.entries(params).filter(([, v]) => v !== '' && v != null)) as Partial<T>
}

function nextDay(date: string): string | undefined {
  return date ? dayjs(date).add(1, 'day').format('YYYY-MM-DD') : undefined
}

/** 기간은 [from, to] 를 [from, to+1일) 로 보낸다 */
export function useAuditLogs(search: AuditLogSearch, page: PageParams) {
  const { to, ...rest } = search
  return useQuery({
    queryKey: auditLogKeys.list(search, page),
    queryFn: () =>
      api.get<PageResponse<AuditLogRow>>(BASE, {
        params: clean({ ...rest, toExclusive: nextDay(to), page: page.page, size: page.size }),
      }),
    placeholderData: keepPreviousData,
  })
}

export function useVerifyAuditLogs() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ from, to }: { from: string; to: string }) =>
      api.get<AuditVerifyResult>(`${BASE}/verify`, { params: clean({ from, toExclusive: nextDay(to) }) }),
    onSuccess: () => qc.invalidateQueries({ queryKey: auditLogKeys.all }),
  })
}

/** [from, to] 가 31일을 넘으면 true (무결성 확인 불가) */
export function verifyRangeTooLong(from: string, to: string): boolean {
  if (!from || !to) return false
  return dayjs(to).add(1, 'day').diff(dayjs(from), 'day') > MAX_VERIFY_DAYS
}
