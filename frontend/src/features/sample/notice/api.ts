import { hashKey, keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from '@/shared/api/client'
import type { PageParams, PageResponse } from '@/shared/api/types'
import { useInvalidatingMutation } from '@/shared/api/query'
import { toExclusiveDate } from '@/shared/lib/date'
import { downloadFile } from '@/shared/lib/download'
import { cleanParams } from '@/shared/lib/utils'
import type { NoticeCategoryStat, NoticeDetail, NoticeForm, NoticeRow, NoticeSearch } from './types'

/*
 * TanStack Query 패턴
 *  - query key 는 factory 로 관리 → invalidate 범위를 명확하게
 *  - 목록은 keepPreviousData 로 페이지 이동 시 깜빡임 방지
 *  - mutation 성공 시 관련 key invalidate (useInvalidatingMutation)
 */
export const noticeKeys = {
  all: ['notices'] as const,
  list: (search: NoticeSearch, page: PageParams) => [...noticeKeys.all, 'list', search, page] as const,
  detail: (id: number) => [...noticeKeys.all, 'detail', id] as const,
  stats: () => [...noticeKeys.all, 'stats'] as const,
}

/** 검색 조건 → query string (빈 값 제외, 끝 날짜는 다음 날 toExclusive) */
const searchParams = <T extends NoticeSearch>({ to, ...rest }: T) => cleanParams({ ...rest, toExclusive: toExclusiveDate(to) })

export function useNoticeList(search: NoticeSearch, page: PageParams) {
  return useQuery({
    queryKey: noticeKeys.list(search, page),
    queryFn: () => api.get<PageResponse<NoticeRow>>('/api/notices', { params: searchParams({ ...search, ...page }) }),
    placeholderData: keepPreviousData,
  })
}

export function useNoticeDetail(id: number | null) {
  return useQuery({
    queryKey: noticeKeys.detail(id ?? 0),
    queryFn: () => api.get<NoticeDetail>(`/api/notices/${id}`),
    enabled: id != null,
  })
}

export function useNoticeStats() {
  return useQuery({
    queryKey: noticeKeys.stats(),
    queryFn: () => api.get<NoticeCategoryStat[]>('/api/notices/stats'),
  })
}

export function useCreateNotice() {
  return useInvalidatingMutation(noticeKeys.all, (form: NoticeForm) => api.post<number>('/api/notices', form))
}

export function useUpdateNotice() {
  return useInvalidatingMutation(noticeKeys.all, ({ id, form }: { id: number; form: NoticeForm }) =>
    api.put<void>(`/api/notices/${id}`, form),
  )
}

/** 삭제한 공지의 상세는 다시 읽지 않는다 (열려 있는 상세 대화상자가 404 를 받지 않도록) */
export function useDeleteNotice() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => api.delete<void>(`/api/notices/${id}`),
    onSuccess: (_data, id) => {
      const deleted = hashKey(noticeKeys.detail(id))
      return qc.invalidateQueries({ queryKey: noticeKeys.all, predicate: (q) => q.queryHash !== deleted })
    },
  })
}

export function downloadNoticeExcel(search: NoticeSearch) {
  return downloadFile('/api/notices/excel', searchParams(search), 'notices.xlsx')
}
