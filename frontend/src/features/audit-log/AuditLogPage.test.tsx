import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http } from 'msw'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes, useNavigate } from 'react-router'
import { useAuthStore } from '@/shared/auth/authStore'
import type { PageResponse } from '@/shared/api/types'
import { renderWithProviders, testAdmin } from '@/test/render'
import { fail, ok, server } from '@/test/server'
import AuditLogPage from './AuditLogPage'
import type { AuditLogRow } from './types'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

function row(overrides: Partial<AuditLogRow>): AuditLogRow {
  return {
    id: 1,
    occurredAt: '2026-12-06T10:00:00.123456',
    actorLoginId: 'admin',
    actorRole: 'ADMIN',
    clientIp: '10.0.0.1',
    traceId: 'trace-1',
    action: 'PERSONAL_DATA_DOWNLOAD',
    targetType: 'USER',
    targetIds: null,
    targetCount: 12,
    reason: '월간 점검',
    result: 'SUCCESS',
    errorCode: null,
    detail: 'keyword=kim',
    ...overrides,
  }
}

function serveRows(rows: AuditLogRow[], onQuery?: (q: URLSearchParams) => void) {
  const page: PageResponse<AuditLogRow> = { content: rows, page: 0, size: 20, totalElements: rows.length, totalPages: 1 }
  server.use(
    http.get('/api/admin/audit-logs', ({ request }) => {
      onQuery?.(new URL(request.url).searchParams)
      return ok(page)
    }),
  )
}

describe('AuditLogPage', () => {
  beforeEach(() => {
    useAuthStore.getState().setSession('tok', testAdmin)
  })

  it('lists rows with action labels and unknown codes as-is', async () => {
    serveRows([
      row({}),
      row({ id: 2, action: 'CUSTOM_X', reason: null, result: 'FAILURE', errorCode: 'C001', targetIds: 'kim01,lee02' }),
    ])
    renderWithProviders(<AuditLogPage />)

    // Radix Select 는 숨은 <select> 에 행위 라벨을 모두 두므로 표 안에서만 찾는다
    const table = await screen.findByRole('table')
    expect(await within(table).findByText('월간 점검')).toBeInTheDocument()
    expect(within(table).getByText('개인정보 다운로드')).toBeInTheDocument()
    expect(within(table).getByText('CUSTOM_X')).toBeInTheDocument()
    expect(within(table).getByText(/kim01,lee02/)).toBeInTheDocument()
    expect(within(table).getByText(/C001/)).toBeInTheDocument()
  })

  it('searches by actor and action', async () => {
    const queries: URLSearchParams[] = []
    serveRows([], (q) => queries.push(q))
    const user = userEvent.setup()
    renderWithProviders(<AuditLogPage />)

    await user.type(await screen.findByLabelText('아이디'), 'kim')
    await user.click(screen.getByRole('combobox', { name: '행위' }))
    await user.click(await screen.findByRole('option', { name: '로그인' }))
    await user.click(screen.getByRole('button', { name: /조회/ }))

    await waitFor(() => expect(queries.at(-1)?.get('actor')).toBe('kim'))
    expect(queries.at(-1)?.get('action')).toBe('LOGIN')
    expect(queries.at(-1)?.get('from')).toMatch(/^\d{4}-\d{2}-\d{2}$/)
  })

  it('shows verify success', async () => {
    serveRows([])
    server.use(http.get('/api/admin/audit-logs/verify', () => ok({ checked: 12, valid: true, firstBrokenId: null })))
    const user = userEvent.setup()
    renderWithProviders(<AuditLogPage />)

    await user.click(await screen.findByRole('button', { name: /무결성 확인/ }))
    expect(await screen.findByText('12건 확인, 이상 없음')).toBeInTheDocument()
  })

  it('shows the first broken id', async () => {
    serveRows([])
    server.use(http.get('/api/admin/audit-logs/verify', () => ok({ checked: 57, valid: false, firstBrokenId: 57 })))
    const user = userEvent.setup()
    renderWithProviders(<AuditLogPage />)

    await user.click(await screen.findByRole('button', { name: /무결성 확인/ }))
    expect(await screen.findByText('#57 부터 기록이 맞지 않습니다')).toBeInTheDocument()
  })

  it('submits a long period and shows the server validation message', async () => {
    serveRows([])
    const reason = '무결성 확인 기간은 31일 이내여야 합니다.'
    const verify = vi.fn(({ request }: { request: Request }) => {
      const query = new URL(request.url).searchParams
      expect(query.get('from')).toBe('2026-01-01')
      expect(query.get('toExclusive')).toBe('2026-03-02')
      return fail(400, 'C001', '입력값이 올바르지 않습니다.', [
        { field: 'toExclusive', rejectedValue: null, reason },
      ])
    })
    server.use(http.get('/api/admin/audit-logs/verify', verify))
    const user = userEvent.setup()
    renderWithProviders(<AuditLogPage />)

    const from = await screen.findByLabelText('시작일')
    await user.clear(from)
    await user.type(from, '2026-01-01')
    const to = screen.getByLabelText('종료일')
    await user.clear(to)
    await user.type(to, '2026-03-01')
    await user.click(screen.getByRole('button', { name: /조회/ }))

    await user.click(screen.getByRole('button', { name: /무결성 확인/ }))
    expect(await screen.findByText(reason)).toBeInTheDocument()
    expect(verify).toHaveBeenCalledOnce()
  })

  it('shows the load error instead of "no records" when the list fails', async () => {
    server.use(http.get('/api/admin/audit-logs', () => fail(500, 'C999', '서버 오류가 발생했습니다.')))
    renderWithProviders(<AuditLogPage />)

    expect(await screen.findByRole('alert')).toHaveTextContent('서버 오류가 발생했습니다.')
    expect(screen.queryByText('감사 기록이 없습니다.')).not.toBeInTheDocument()
  })

  it('hides an earlier verify result once the period changes outside the search form (browser back/forward)', async () => {
    serveRows([])
    server.use(http.get('/api/admin/audit-logs/verify', () => ok({ checked: 12, valid: true, firstBrokenId: null })))
    function GoToOtherPeriod() {
      const navigate = useNavigate()
      return (
        <button type="button" onClick={() => navigate('/audit?from=2026-11-01&to=2026-11-07')}>
          다른 기간으로
        </button>
      )
    }
    const user = userEvent.setup()
    renderWithProviders(
      <Routes>
        <Route
          path="/audit"
          element={
            <>
              <AuditLogPage />
              <GoToOtherPeriod />
            </>
          }
        />
      </Routes>,
      { route: '/audit?from=2026-12-01&to=2026-12-07' },
    )

    await user.click(await screen.findByRole('button', { name: /무결성 확인/ }))
    expect(await screen.findByText('12건 확인, 이상 없음')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '다른 기간으로' }))
    await waitFor(() => expect(screen.queryByText('12건 확인, 이상 없음')).not.toBeInTheDocument())
  })

  it('ignores a malformed date in the URL instead of sending Invalid Date', async () => {
    const queries: URLSearchParams[] = []
    serveRows([], (q) => queries.push(q))
    renderWithProviders(
      <Routes>
        <Route path="/audit" element={<AuditLogPage />} />
      </Routes>,
      { route: '/audit?to=abc' },
    )

    await waitFor(() => expect(queries.length).toBeGreaterThan(0))
    expect(queries.at(-1)?.get('toExclusive')).toMatch(/^\d{4}-\d{2}-\d{2}$/)
  })
})
