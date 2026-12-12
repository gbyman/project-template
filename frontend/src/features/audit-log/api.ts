import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { api } from '@/shared/api/client'
import type { PageParams, PageResponse } from '@/shared/api/types'
import { useInvalidatingMutation } from '@/shared/api/query'
import { rangeParams } from '@/shared/lib/date'
import type { AuditLogRow, AuditLogSearch, AuditVerifyResult } from './types'

/** 감사 로그 (ADMIN) - 조회·무결성 확인도 감사 로그에 남으므로 확인 후 목록을 다시 읽는다 */
export const auditLogKeys = {
  all: ['admin-audit-logs'] as const,
  lists: () => [...auditLogKeys.all, 'list'] as const,
  list: (search: AuditLogSearch, page: PageParams) => [...auditLogKeys.all, 'list', search, page] as const,
}

const BASE = '/api/admin/audit-logs'

/** 기간은 [from, to] 를 [from, to+1일) 로 보낸다 */
export function useAuditLogs(search: AuditLogSearch, page: PageParams) {
  return useQuery({
    queryKey: auditLogKeys.list(search, page),
    queryFn: () => api.get<PageResponse<AuditLogRow>>(BASE, { params: rangeParams({ ...search, ...page }) }),
    placeholderData: keepPreviousData,
  })
}

export function useVerifyAuditLogs() {
  return useInvalidatingMutation(auditLogKeys.all, ({ from, to }: { from: string; to: string }) =>
    api.get<AuditVerifyResult>(`${BASE}/verify`, { params: rangeParams({ from, to }) }),
  )
}
