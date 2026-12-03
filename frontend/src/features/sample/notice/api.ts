import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from '@/shared/api/client'
import type { PageParams, PageResponse } from '@/shared/api/types'
import { downloadFile } from '@/shared/lib/download'
import type { NoticeCategoryStat, NoticeDetail, NoticeForm, NoticeRow, NoticeSearch } from './types'

/*
 * TanStack Query 패턴
 *  - query key 는 factory 로 관리 → invalidate 범위를 명확하게
 *  - 목록은 keepPreviousData 로 페이지 이동 시 깜빡임 방지
 *  - mutation 성공 시 관련 key invalidate
 */
export const noticeKeys = {
  all: ['notices'] as const,
  list: (search: NoticeSearch, page: PageParams) => [...noticeKeys.all, 'list', search, page] as const,
  detail: (id: number) => [...noticeKeys.all, 'detail', id] as const,
  stats: () => [...noticeKeys.all, 'stats'] as const,
}

/** 빈 문자열 파라미터는 보내지 않는다 (BE 에서 "" 를 조건으로 인식하지 않도록) */
function clean<T extends object>(params: T): Partial<T> {
  return Object.fromEntries(Object.entries(params).filter(([, v]) => v !== '' && v != null)) as Partial<T>
}

export function useNoticeList(search: NoticeSearch, page: PageParams) {
  return useQuery({
    queryKey: noticeKeys.list(search, page),
    queryFn: () => api.get<PageResponse<NoticeRow>>('/api/notices', { params: clean({ ...search, ...page }) }),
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
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (form: NoticeForm) => api.post<number>('/api/notices', form),
    onSuccess: () => qc.invalidateQueries({ queryKey: noticeKeys.all }),
  })
}

export function useUpdateNotice() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, form }: { id: number; form: NoticeForm }) => api.put<void>(`/api/notices/${id}`, form),
    onSuccess: () => qc.invalidateQueries({ queryKey: noticeKeys.all }),
  })
}

export function useDeleteNotice() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => api.delete<void>(`/api/notices/${id}`),
    onSuccess: () => qc.invalidateQueries({ queryKey: noticeKeys.all }),
  })
}

export function downloadNoticeExcel(search: NoticeSearch) {
  return downloadFile('/api/notices/excel', clean(search), 'notices.xlsx')
}
