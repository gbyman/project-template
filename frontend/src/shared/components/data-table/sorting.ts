import type { SortingState } from '@tanstack/react-table'
import type { PageParams } from '@/shared/api/types'

/** 서버 정렬 파라미터 → DataTable sorting */
export function toSorting(page: PageParams): SortingState {
  return page.sort ? [{ id: page.sort, desc: page.direction === 'DESC' }] : []
}

/** DataTable 정렬 변경 → 서버 정렬 파라미터 (첫 페이지로, 정렬이 비면 defaultSort 내림차순) */
export function withSorting(page: PageParams, sorting: SortingState, defaultSort: string): PageParams {
  const s = sorting[0]
  return { ...page, page: 0, sort: s?.id ?? defaultSort, direction: s ? (s.desc ? 'DESC' : 'ASC') : 'DESC' }
}
