import { useMemo, useState, type SubmitEvent } from 'react'
import { useQueryClient, type QueryKey } from '@tanstack/react-query'
import type { SortingState } from '@tanstack/react-table'
import { useSearchParams } from 'react-router'
import type { PageParams } from '@/shared/api/types'
import { PAGE_SIZE_OPTIONS } from '@/shared/components/data-table/pageSize'
import { dateRangeError, isValidDate } from '@/shared/lib/date'
import { toSorting, withSorting } from '@/shared/components/data-table/sorting'

interface Options<T> {
  /** 첫 페이지 상태. sort 가 있으면 정렬 가능한 표가 된다 (정렬을 풀면 이 컬럼 내림차순) */
  page?: PageParams
  /** 검색 버튼을 누를 때 폼 값 정리. 문자열 조건의 앞뒤 공백은 이 훅이 먼저 뗀다 - 그 밖의 정리가 필요할 때만 지정 */
  normalize?: (form: T) => T
  /** URL 쿼리 → 검색 조건 복원 (boolean·enum 등 커스텀 파싱이 필요할 때 지정) */
  parse?: (params: URLSearchParams, defaults: T) => T
  /** 목록 쿼리 key 의 앞부분 (예: xxxKeys.lists()). 조건 그대로 "조회"를 누르면 이 쿼리만 다시 읽는다 (없으면 화면의 활성 쿼리 전부) */
  listKey?: QueryKey
}

const FIRST_PAGE: PageParams = { page: 0, size: 20 }
const RESERVED_PAGE_KEYS = new Set(['page', 'size', 'sort', 'direction'])

/** URL 쿼리에서 허용된 enum 값만 복원한다 */
export function parseEnumParam<T extends string>(value: string | null, allowed: readonly T[]): T | undefined {
  return value !== null && (allowed as readonly string[]).includes(value) ? (value as T) : undefined
}

/** URL 쿼리에서 boolean 값을 복원한다 ('true' | 'false') */
export function parseBooleanParam(value: string | null): boolean | undefined {
  if (value === 'true') return true
  if (value === 'false') return false
  return undefined
}

/**
 * parse 옵션용: URL 에 key 가 없으면 기본값, 있으면 그 값 (빈 값·허용되지 않은 값은 "전체" = undefined).
 * `parseEnumParam(...) ?? defaults.x` 로 쓰면 "전체"로 비운 조건이 기본값으로 되돌아간다.
 */
export function enumParam<T extends string>(
  params: URLSearchParams,
  key: string,
  allowed: readonly T[],
  fallback?: T,
): T | undefined {
  return params.has(key) ? parseEnumParam(params.get(key), allowed) : fallback
}

/**
 * parse 옵션용 날짜(yyyy-MM-dd) - URL 에 없으면 기본값, 빈 값은 "기간 없음"(''), 형식이 틀리거나 없는 날짜(2026-02-30)는 기본값.
 * 검사 없이 쓰면 "Invalid Date" 가 서버로 간다.
 */
export function dateParam(params: URLSearchParams, key: string, fallback: string): string {
  if (!params.has(key)) return fallback
  const value = params.get(key) ?? ''
  if (value === '') return ''
  return isValidDate(value) ? value : fallback
}

/** parse 옵션용 boolean - {@link enumParam} 과 같은 규칙 */
export function booleanParam(params: URLSearchParams, key: string, fallback?: boolean): boolean | undefined {
  return params.has(key) ? parseBooleanParam(params.get(key)) : fallback
}

function parseNonNegativeInt(value: string | null, fallback: number): number {
  if (value === null || !/^\d+$/.test(value)) return fallback
  const n = Number(value)
  return Number.isSafeInteger(n) ? n : fallback
}

function parsePositiveInt(value: string | null, fallback: number): number {
  const n = parseNonNegativeInt(value, fallback)
  return n > 0 ? n : fallback
}

function defaultParseSearch<T extends object>(params: URLSearchParams, defaults: T): T {
  const next = { ...defaults } as Record<string, unknown>
  for (const key of Object.keys(defaults)) {
    if (RESERVED_PAGE_KEYS.has(key) || !params.has(key)) continue
    const raw = params.get(key)
    const def = next[key]
    if (typeof def === 'boolean') {
      next[key] = raw === '' ? undefined : (parseBooleanParam(raw) ?? def) // 빈 값 = "전체"로 비운 조건
    } else if (def === undefined && (raw === 'true' || raw === 'false')) {
      next[key] = raw === 'true' // 기본값이 없는 boolean 조건 - 문자열 'false' 는 참으로 취급되므로 boolean 으로
    } else if (raw !== null) {
      next[key] = raw
    }
  }
  return next as T
}

function parsePageParams(params: URLSearchParams, defaults: PageParams): PageParams {
  const page = parseNonNegativeInt(params.get('page'), defaults.page)
  // 화면이 고를 수 있는 크기만 (5000 같은 값은 서버 상한 1000 과 어긋나고 선택 칸이 비어 보인다)
  const requested = parsePositiveInt(params.get('size'), defaults.size)
  const size = requested === defaults.size || PAGE_SIZE_OPTIONS.includes(requested) ? requested : defaults.size
  if (!defaults.sort) return { page, size }
  const sort = params.get('sort') || defaults.sort
  const rawDir = params.get('direction')
  const direction: 'ASC' | 'DESC' =
    rawDir === 'ASC' || rawDir === 'DESC' ? rawDir : (defaults.direction ?? 'DESC')
  return { page, size, sort, direction }
}

/** 문자열 조건의 앞뒤 공백을 뗀다 (공백만 친 검색어 = 조건 없음) */
function trimStrings<T extends object>(form: T): T {
  return Object.fromEntries(Object.entries(form).map(([k, v]) => [k, typeof v === 'string' ? v.trim() : v])) as T
}

function buildSearchParams<T extends object>(
  search: T,
  defaults: T,
  page: PageParams,
  defaultPage: PageParams,
): URLSearchParams {
  const params = new URLSearchParams()
  const searchRecord = search as Record<string, unknown>
  const defaultRecord = defaults as Record<string, unknown>

  for (const key of Object.keys(defaultRecord)) {
    if (RESERVED_PAGE_KEYS.has(key)) continue
    const value = searchRecord[key]
    const def = defaultRecord[key]
    if (value === def) continue
    if (value === undefined || value === null || value === '') {
      // 기본값이 비어 있지 않았는데 명시적으로 비운 경우에만 빈 문자열로 기록
      if (def !== undefined && def !== null && def !== '') params.set(key, '')
      continue
    }
    params.set(key, String(value))
  }

  if (page.page !== defaultPage.page) params.set('page', String(page.page))
  if (page.size !== defaultPage.size) params.set('size', String(page.size))
  if (defaultPage.sort) {
    const defaultDir = defaultPage.direction ?? 'DESC'
    if (page.sort && page.sort !== defaultPage.sort) params.set('sort', page.sort)
    if (page.direction && page.direction !== defaultDir) params.set('direction', page.direction)
  }
  return params
}

/**
 * 목록 화면의 검색폼(form) · 적용된 검색 조건(search) · 페이지 상태.
 * 적용된 조건과 페이지는 URL 쿼리스트링과 동기화되어 새로고침·뒤로가기 시에도 상태가 유지된다.
 * 검색·초기화는 첫 페이지로 간다. tableProps 는 DataTable 에 그대로 펼친다.
 * <pre>
 * const { form, setForm, search, pageParams, onSearch, onReset, tableProps } =
 *   useListSearch(() => INITIAL_SEARCH, { page: { page: 0, size: 20, sort: 'createdAt', direction: 'DESC' } })
 * &lt;DataTable columns={columns} data={...} totalElements={...} {...tableProps} /&gt;
 * </pre>
 */
export function useListSearch<T extends object>(
  initialSearch: () => T,
  { page: defaultPage = FIRST_PAGE, normalize, parse, listKey }: Options<T> = {},
) {
  const queryClient = useQueryClient()
  const [defaults] = useState<T>(initialSearch)
  const [searchParams, setSearchParams] = useSearchParams()
  const searchKey = searchParams.toString()

  const search = useMemo(() => {
    const params = new URLSearchParams(searchKey)
    return parse ? parse(params, defaults) : defaultParseSearch(params, defaults)
  }, [searchKey, defaults, parse])

  const pageParams = useMemo(
    () =>
      parsePageParams(new URLSearchParams(searchKey), {
        page: defaultPage.page,
        size: defaultPage.size,
        sort: defaultPage.sort,
        direction: defaultPage.direction,
      }),
    [searchKey, defaultPage.page, defaultPage.size, defaultPage.sort, defaultPage.direction],
  )

  // 검색 조건이 바뀔 때만(조회·초기화·뒤로가기) 폼을 맞춘다 - 페이지·크기·정렬만 바뀌면 입력 중인 값을 지우지 않는다
  const conditionKey = useMemo(() => {
    const params = new URLSearchParams(searchKey)
    RESERVED_PAGE_KEYS.forEach((key) => params.delete(key))
    return params.toString()
  }, [searchKey])
  const [form, setForm] = useState<T>(search)
  const [prevConditionKey, setPrevConditionKey] = useState(conditionKey)
  if (prevConditionKey !== conditionKey) {
    setPrevConditionKey(conditionKey)
    setForm(search)
  }

  const updateUrl = (nextSearch: T, nextPage: PageParams) => {
    setSearchParams(buildSearchParams(nextSearch, defaults, nextPage, defaultPage), { replace: true })
  }

  const onSearch = (e?: SubmitEvent) => {
    e?.preventDefault()
    const trimmed = trimStrings(form)
    const next = normalize ? normalize(trimmed) : trimmed
    // 시작일 > 종료일이면 조회하지 않는다 (DateRangeFields 가 칸 아래에 오류를 보인다)
    const range = next as { from?: unknown; to?: unknown }
    if (typeof range.from === 'string' && typeof range.to === 'string' && dateRangeError(range.from, range.to)) return
    setForm(next)
    const params = buildSearchParams(next, defaults, { ...pageParams, page: 0 }, defaultPage)
    if (params.toString() === searchKey) {
      // 조건이 그대로면 URL·query key 가 같아 다시 읽지 않는다 - "조회"는 화면을 새로 읽는 버튼이기도 하다
      void queryClient.refetchQueries(listKey ? { queryKey: listKey, type: 'active' } : { type: 'active' })
      return
    }
    setSearchParams(params, { replace: true })
  }

  const onReset = () => {
    const initial = initialSearch()
    setForm(initial)
    updateUrl(initial, { ...defaultPage, page: 0 })
  }

  const defaultSort = defaultPage.sort
  const tableProps = {
    pageIndex: pageParams.page,
    pageSize: pageParams.size,
    onPageChange: (pageIndex: number) => updateUrl(search, { ...pageParams, page: pageIndex }),
    onPageSizeChange: (size: number) => updateUrl(search, { ...pageParams, size, page: 0 }),
    ...(defaultSort
      ? {
          sorting: toSorting(pageParams),
          onSortingChange: (sorting: SortingState) => updateUrl(search, withSorting(pageParams, sorting, defaultSort)),
        }
      : {}),
  }

  return { form, setForm, search, pageParams, onSearch, onReset, tableProps }
}
