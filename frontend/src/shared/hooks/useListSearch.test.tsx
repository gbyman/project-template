import { screen } from '@testing-library/react'
import { Link, Route, Routes, useNavigate } from 'react-router'
import { describe, expect, it } from 'vitest'
import { renderWithProviders } from '@/test/render'
import { parseBooleanParam, parseEnumParam, useListSearch } from './useListSearch'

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
        {JSON.stringify({ keyword: search.keyword, role: search.role, enabled: search.enabled, page: pageParams.page })}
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
      JSON.stringify({ keyword: '점검', role: 'ADMIN', enabled: true, page: 2 }),
    )

    await user.click(screen.getByRole('link', { name: '상세로 이동' }))
    expect(screen.getByText('상세 화면')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '뒤로가기' }))
    expect(screen.getByTestId('state')).toHaveTextContent(
      JSON.stringify({ keyword: '점검', role: 'ADMIN', enabled: true, page: 2 }),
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

    expect(screen.getByTestId('state')).toHaveTextContent(JSON.stringify({ keyword: 'ok', page: 0 }))

    await user.click(screen.getByRole('button', { name: '초기화' }))
    expect(screen.getByTestId('state')).toHaveTextContent(JSON.stringify({ keyword: '', page: 0 }))
  })
})
