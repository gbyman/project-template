import { screen } from '@testing-library/react'
import { useQuery } from '@tanstack/react-query'
import { Link, Route, Routes, useNavigate } from 'react-router'
import { describe, expect, it } from 'vitest'
import { renderWithProviders } from '@/test/render'
import { booleanParam, dateParam, enumParam, parseBooleanParam, parseEnumParam, useListSearch } from './useListSearch'

interface DemoSearch {
  keyword: string
  role?: 'ADMIN' | 'USER'
  enabled?: boolean
}

const INITIAL: DemoSearch = { keyword: '', role: undefined, enabled: undefined }
const PAGE = { page: 0, size: 20, sort: 'createdAt', direction: 'DESC' as const }

function ListProbe() {
  const { form, setForm, search, pageParams, onSearch, onReset, tableProps } = useListSearch(() => INITIAL, {
    page: PAGE,
    normalize: (f) => ({ ...f, keyword: f.keyword.trim() }),
    parse: (params, defaults) => ({
      keyword: params.get('keyword') ?? defaults.keyword,
      role: parseEnumParam(params.get('role'), ['ADMIN', 'USER'] as const) ?? defaults.role,
      enabled: parseBooleanParam(params.get('enabled')) ?? defaults.enabled,
    }),
  })

  return (
    <div>
      <form onSubmit={onSearch}>
        <input
          aria-label="검색어"
          value={form.keyword}
          onChange={(e) => setForm((f) => ({ ...f, keyword: e.target.value }))}
        />
        <button type="button" onClick={() => setForm((f) => ({ ...f, role: 'ADMIN', enabled: true }))}>
          필터 설정
        </button>
        <button type="submit">조회</button>
        <button type="button" onClick={onReset}>
          초기화
        </button>
      </form>
      <button type="button" onClick={() => tableProps.onPageChange(2)}>
        3페이지
      </button>
      <Link to="/detail">상세로 이동</Link>
      <p data-testid="state">
        {JSON.stringify({ keyword: search.keyword, role: search.role, enabled: search.enabled, page: pageParams.page, size: pageParams.size })}
      </p>
    </div>
  )
}

function DetailProbe() {
  const navigate = useNavigate()
  return (
    <div>
      <p>상세 화면</p>
      <button type="button" onClick={() => navigate(-1)}>
        뒤로가기
      </button>
    </div>
  )
}

interface FilterSearch {
  keyword: string
  role?: 'ADMIN' | 'USER'
  enabled?: boolean
}

/** 기본값이 있는 필터 - "전체"(undefined)로 바꿔 조회할 수 있어야 한다 */
function FilterProbe({ customParse }: { customParse: boolean }) {
  const { search, setForm, onSearch } = useListSearch<FilterSearch>(
    () => ({ keyword: '', role: 'USER', enabled: true }),
    customParse
      ? {
          parse: (params, defaults) => ({
            keyword: params.get('keyword') ?? defaults.keyword,
            role: enumParam(params, 'role', ['ADMIN', 'USER'] as const, defaults.role),
            enabled: booleanParam(params, 'enabled', defaults.enabled),
          }),
        }
      : {},
  )
  return (
    <form onSubmit={onSearch}>
      <button type="button" onClick={() => setForm((f) => ({ ...f, role: undefined, enabled: undefined }))}>
        전체로
      </button>
      <button type="submit">조회</button>
      <p data-testid="filters">{JSON.stringify({ role: search.role || 'ALL', enabled: search.enabled ?? 'ALL' })}</p>
    </form>
  )
}

describe('useListSearch filters with defaults', () => {
  it.each([true, false])('can clear a filter that has a default (custom parse: %s)', async (customParse) => {
    const { user } = renderWithProviders(
      <Routes>
        <Route path="/list" element={<FilterProbe customParse={customParse} />} />
      </Routes>,
      { route: '/list' },
    )
    expect(screen.getByTestId('filters')).toHaveTextContent('{"role":"USER","enabled":true}')

    await user.click(screen.getByRole('button', { name: '전체로' }))
    await user.click(screen.getByRole('button', { name: '조회' }))

    expect(screen.getByTestId('filters')).toHaveTextContent('{"role":"ALL","enabled":"ALL"}')
  })
})

describe('useListSearch page size from the URL', () => {
  it.each([
    ['/list?size=5000', 20],
    ['/list?size=7', 20],
    ['/list?size=50', 50],
  ])('%s → size %i (only the offered page sizes)', (route, size) => {
    renderWithProviders(
      <Routes>
        <Route path="/list" element={<ListProbe />} />
      </Routes>,
      { route },
    )
    expect(screen.getByTestId('state')).toHaveTextContent(`"size":${size}`)
  })
})

describe('useListSearch', () => {
  it('keeps typed but unsubmitted conditions when the page changes', async () => {
    const { user } = renderWithProviders(
      <Routes>
        <Route path="/list" element={<ListProbe />} />
      </Routes>,
      { route: '/list' },
    )

    await user.type(screen.getByLabelText('검색어'), '입력 중')
    await user.click(screen.getByRole('button', { name: '3페이지' }))

    expect(screen.getByTestId('state')).toHaveTextContent('"page":2')
    expect(screen.getByLabelText('검색어')).toHaveValue('입력 중')
  })

  it('preserves applied search, filters and page after navigating away and back', async () => {
    const { user } = renderWithProviders(
      <Routes>
        <Route path="/list" element={<ListProbe />} />
        <Route path="/detail" element={<DetailProbe />} />
      </Routes>,
      { route: '/list' },
    )

    await user.type(screen.getByLabelText('검색어'), '  점검  ')
    await user.click(screen.getByRole('button', { name: '필터 설정' }))
    await user.click(screen.getByRole('button', { name: '조회' }))
    await user.click(screen.getByRole('button', { name: '3페이지' }))

    expect(screen.getByTestId('state')).toHaveTextContent(
      JSON.stringify({ keyword: '점검', role: 'ADMIN', enabled: true, page: 2, size: 20 }),
    )

    await user.click(screen.getByRole('link', { name: '상세로 이동' }))
    expect(screen.getByText('상세 화면')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '뒤로가기' }))
    expect(screen.getByTestId('state')).toHaveTextContent(
      JSON.stringify({ keyword: '점검', role: 'ADMIN', enabled: true, page: 2, size: 20 }),
    )
    expect(screen.getByLabelText('검색어')).toHaveValue('점검')
  })

  it('falls back safely when URL has invalid query values and clears on reset', async () => {
    const { user } = renderWithProviders(
      <Routes>
        <Route path="/list" element={<ListProbe />} />
      </Routes>,
      { route: '/list?keyword=ok&role=HACK&enabled=maybe&page=-5&size=0' },
    )

    expect(screen.getByTestId('state')).toHaveTextContent(JSON.stringify({ keyword: 'ok', page: 0, size: 20 }))

    await user.click(screen.getByRole('button', { name: '초기화' }))
    expect(screen.getByTestId('state')).toHaveTextContent(JSON.stringify({ keyword: '', page: 0, size: 20 }))
  })
})

let probeFetches = 0

function RefreshProbe() {
  const { search, pageParams, onSearch } = useListSearch(() => ({ keyword: '' }))
  const { data } = useQuery({
    queryKey: ['refresh-probe', search, pageParams],
    queryFn: () => ++probeFetches,
    staleTime: 30_000,
  })
  return (
    <form onSubmit={onSearch}>
      <button type="submit">조회</button>
      <p data-testid="fetches">{data}</p>
    </form>
  )
}

describe('useListSearch search button', () => {
  it('reloads the list even when the conditions did not change', async () => {
    probeFetches = 0
    const { user } = renderWithProviders(
      <Routes>
        <Route path="/list" element={<RefreshProbe />} />
      </Routes>,
      { route: '/list' },
    )
    expect(await screen.findByText('1')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '조회' }))
    expect(await screen.findByText('2')).toBeInTheDocument()
  })
})

let listFetches = 0
let otherFetches = 0

function ScopedRefreshProbe() {
  const { search, pageParams, onSearch } = useListSearch(() => ({ keyword: '' }), { listKey: ['scoped', 'list'] })
  const list = useQuery({ queryKey: ['scoped', 'list', search, pageParams], queryFn: () => ++listFetches, staleTime: 30_000 })
  const other = useQuery({ queryKey: ['scoped', 'jobs'], queryFn: () => ++otherFetches, staleTime: 30_000 })
  return (
    <form onSubmit={onSearch}>
      <button type="submit">조회</button>
      <p data-testid="counts">{`${list.data}/${other.data}`}</p>
    </form>
  )
}

describe('useListSearch search button scope', () => {
  it('reloads only the list query, not the other queries on the screen', async () => {
    listFetches = 0
    otherFetches = 0
    const { user } = renderWithProviders(
      <Routes>
        <Route path="/list" element={<ScopedRefreshProbe />} />
      </Routes>,
      { route: '/list' },
    )
    expect(await screen.findByText('1/1')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '조회' }))
    expect(await screen.findByText('2/1')).toBeInTheDocument()
  })
})

describe('dateParam', () => {
  it.each([
    ['to=2026-12-01', '2026-12-01'],
    ['to=abc', 'DEFAULT'],
    ['to=2026-02-30', 'DEFAULT'],
    ['to=', ''],
    ['', 'DEFAULT'],
  ])('%s → %s', (query, expected) => {
    expect(dateParam(new URLSearchParams(query), 'to', 'DEFAULT')).toBe(expected)
  })
})

/** parse 를 주지 않은 화면 - 기본값이 없는 조건은 타입을 모른다 */
function DefaultParseProbe() {
  const { form, setForm, search, onSearch } = useListSearch<{ enabled?: boolean; from?: string; to?: string }>(() => ({
    enabled: undefined,
    from: '',
    to: '',
  }))
  return (
    <form onSubmit={onSearch}>
      <button type="button" onClick={() => setForm((f) => ({ ...f, from: '2026-12-10', to: '2026-12-01' }))}>
        거꾸로 된 기간
      </button>
      <button type="submit">조회</button>
      <p data-testid="form">{JSON.stringify(form)}</p>
      <p data-testid="search">{JSON.stringify({ enabled: search.enabled, type: typeof search.enabled, from: search.from })}</p>
    </form>
  )
}

describe('useListSearch default parse', () => {
  /** 'false' 문자열은 참으로 취급된다 - URL 의 true/false 는 boolean 으로 복원 */
  it('restores true/false from the URL as booleans when the default is undefined', () => {
    renderWithProviders(
      <Routes>
        <Route path="/list" element={<DefaultParseProbe />} />
      </Routes>,
      { route: '/list?enabled=false' },
    )
    expect(screen.getByTestId('search')).toHaveTextContent('"enabled":false,"type":"boolean"')
  })

  /** 시작일이 종료일보다 늦으면 화면이 오류를 보이고, 조회는 하지 않는다 */
  it('does not search when the start date is after the end date', async () => {
    const { user } = renderWithProviders(
      <Routes>
        <Route path="/list" element={<DefaultParseProbe />} />
      </Routes>,
      { route: '/list' },
    )
    await user.click(screen.getByRole('button', { name: '거꾸로 된 기간' }))
    await user.click(screen.getByRole('button', { name: '조회' }))
    expect(screen.getByTestId('search')).toHaveTextContent('"from":""')
  })
})
