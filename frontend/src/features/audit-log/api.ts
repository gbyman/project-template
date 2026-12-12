import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { api } from '@/shared/api/client'
import type { PageParams, PageResponse } from '@/shared/api/types'
import { useInvalidatingMutation } from '@/shared/api/query'
import { dayjs, daysAgo, rangeParams, today } from '@/shared/lib/date'
import type { AuditLogRow, AuditLogSearch, AuditVerifyResult } from './types'

/** 감사 로그 (ADMIN) - 조회·무결성 확인도 감사 로그에 남으므로 확인 후 목록을 다시 읽는다 */
export const auditLogKeys = {
  all: ['admin-audit-logs'] as const,
  lists: () => [...auditLogKeys.all, 'list'] as const,
  list: (search: AuditLogSearch, page: PageParams) => [...auditLogKeys.all, 'list', search, page] as const,
}

const BASE = '/api/admin/audit-logs'
/** 무결성 확인 최대 기간 (백엔드 AuditLogQueryService.MAX_VERIFY_DAYS) */
export const MAX_VERIFY_DAYS = 31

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

/** 기간을 비웠을 때 백엔드 기본값 (AuditLogQueryService.DEFAULT_DAYS: 오늘 포함 7일) */
const DEFAULT_VERIFY_DAYS = 7

/** [from, to] 가 31일을 넘으면 true (무결성 확인 불가). 빈 날짜는 백엔드처럼 기본값(7일 전 ~ 오늘)으로 본다 */
export function verifyRangeTooLong(from: string, to: string): boolean {
  const start = from || daysAgo(DEFAULT_VERIFY_DAYS - 1)
  const end = to || today()
  return dayjs(end).add(1, 'day').diff(dayjs(start), 'day') > MAX_VERIFY_DAYS
}
