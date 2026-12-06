import type { SortingState } from '@tanstack/react-table'
import type { PageParams } from '@/shared/api/types'

/** 검색 Select 의 "전체" 값 (Radix Select 는 빈 문자열 값을 쓸 수 없다) */
export const ALL = '__ALL__'

/** 서버 정렬 파라미터 → DataTable sorting */
export function toSorting(page: PageParams): SortingState {
  return page.sort ? [{ id: page.sort, desc: page.direction === 'DESC' }] : []
}

/** DataTable 정렬 변경 → 서버 정렬 파라미터 (첫 페이지로, 정렬을 풀면 defaultSort 내림차순) */
export function withSorting(page: PageParams, sorting: SortingState, defaultSort: string): PageParams {
  const s = sorting[0]
  return { ...page, page: 0, sort: s?.id ?? defaultSort, direction: s ? (s.desc ? 'DESC' : 'ASC') : 'DESC' }
}
