import { useState, type FormEvent } from 'react'
import type { SortingState } from '@tanstack/react-table'
import type { PageParams } from '@/shared/api/types'
import { toSorting, withSorting } from '@/shared/components/data-table/sorting'

interface Options<T> {
  /** 첫 페이지 상태. sort 가 있으면 정렬 가능한 표가 된다 (정렬을 풀면 이 컬럼 내림차순) */
  page?: PageParams
  /** 검색 버튼을 누를 때 폼 값 정리 (예: 공백 trim) */
  normalize?: (form: T) => T
}

const FIRST_PAGE: PageParams = { page: 0, size: 20 }

/**
 * 목록 화면의 검색폼(form) · 적용된 검색 조건(search) · 페이지 상태.
 * 검색·초기화는 첫 페이지로 간다. tableProps 는 DataTable 에 그대로 펼친다.
 * <pre>
 * const { form, setForm, search, pageParams, onSearch, onReset, tableProps } =
 *   useListSearch(() => INITIAL_SEARCH, { page: { page: 0, size: 20, sort: 'createdAt', direction: 'DESC' } })
 * &lt;DataTable columns={columns} data={...} totalElements={...} {...tableProps} /&gt;
 * </pre>
 */
export function useListSearch<T>(initialSearch: () => T, { page = FIRST_PAGE, normalize }: Options<T> = {}) {
  const [form, setForm] = useState<T>(initialSearch)
  const [search, setSearch] = useState<T>(form)
  const [pageParams, setPageParams] = useState<PageParams>(page)
  const toFirstPage = () => setPageParams((p) => ({ ...p, page: 0 }))

  const onSearch = (e?: FormEvent) => {
    e?.preventDefault()
    setSearch(normalize ? normalize(form) : form)
    toFirstPage()
  }

  const onReset = () => {
    const initial = initialSearch()
    setForm(initial)
    setSearch(initial)
    toFirstPage()
  }

  const defaultSort = page.sort
  const tableProps = {
    pageIndex: pageParams.page,
    pageSize: pageParams.size,
    onPageChange: (pageIndex: number) => setPageParams((p) => ({ ...p, page: pageIndex })),
    onPageSizeChange: (size: number) => setPageParams((p) => ({ ...p, size, page: 0 })),
    ...(defaultSort
      ? {
          sorting: toSorting(pageParams),
          onSortingChange: (sorting: SortingState) => setPageParams((p) => withSorting(p, sorting, defaultSort)),
        }
      : {}),
  }

  return { form, setForm, search, pageParams, onSearch, onReset, tableProps }
}
