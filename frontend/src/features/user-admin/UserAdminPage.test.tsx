import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { toast } from 'sonner'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useAuthStore } from '@/shared/auth/authStore'
import type { PageResponse } from '@/shared/api/types'
import { renderWithProviders, testAdmin } from '@/test/render'
import { ok, server } from '@/test/server'
import UserAdminPage from './UserAdminPage'
import type { UserRow } from './types'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

function row(overrides: Partial<UserRow>): UserRow {
  return {
    id: 10,
    loginId: 'kim01',
    name: '김철수',
    email: null,
    role: 'USER',
    enabled: true,
    locked: false,
    passwordChangeRequired: false,
    createdAt: '2026-12-01T10:00:00',
    ...overrides,
  }
}

function serveUsers(rows: UserRow[]) {
  const page: PageResponse<UserRow> = { content: rows, page: 0, size: 20, totalElements: rows.length, totalPages: 1 }
  server.use(http.get('/api/admin/users', () => ok(page)))
}

describe('UserAdminPage role change', () => {
  beforeEach(() => {
    useAuthStore.getState().setSession('tok', testAdmin)
  })

  it('promotes a user after confirming', async () => {
    serveUsers([row({})])
    let body: unknown
    server.use(
      http.patch('/api/admin/users/:loginId/role', async ({ request }) => {
        body = await request.json()
        return ok(null)
      }),
    )
    const user = userEvent.setup()
    renderWithProviders(<UserAdminPage />)

    await user.click(await screen.findByRole('button', { name: '관리자로 변경' }))
    const dialog = await screen.findByRole('alertdialog')
    expect(within(dialog).getByText('김철수(kim01)의 역할을 관리자로 바꿉니다. 다시 로그인해야 반영됩니다.')).toBeInTheDocument()
    await user.click(within(dialog).getByRole('button', { name: '확인' }))

    await waitFor(() => expect(body).toEqual({ role: 'ADMIN' }))
    await waitFor(() => expect(toast.success).toHaveBeenCalledWith('권한을 변경했습니다.'))
  })

  it('offers demotion for admins', async () => {
    serveUsers([row({ loginId: 'lee01', name: '이영희', role: 'ADMIN' })])
    renderWithProviders(<UserAdminPage />)
    expect(await screen.findByRole('button', { name: '사용자로 변경' })).toBeEnabled()
  })

  it('disables role change for myself', async () => {
    serveUsers([row({ loginId: testAdmin.loginId, name: testAdmin.name, role: 'ADMIN' })])
    renderWithProviders(<UserAdminPage />)
    const button = await screen.findByRole('button', { name: '사용자로 변경' })
    expect(button).toBeDisabled()
    // 비활성 버튼은 마우스 이벤트를 받지 않아(pointer-events-none) title 이 안 뜬다 - 감싼 요소가 설명을 보인다
    const hint = screen.getByTitle('자기 자신의 권한은 바꿀 수 없습니다.')
    expect(hint).not.toBeDisabled()
    expect(hint).toContainElement(button)
    const disable = screen.getByRole('button', { name: '사용 중지' })
    expect(screen.getByTitle('자기 자신은 사용 중지할 수 없습니다.')).toContainElement(disable)
  })
})

describe('UserAdminPage excel download', () => {
  beforeEach(() => {
    useAuthStore.getState().setSession('tok', testAdmin)
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: vi.fn(() => 'blob:mock'), revokeObjectURL: vi.fn() }))
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
  })

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('downloads users excel with the reason and the applied search', async () => {
    serveUsers([row({})])
    let keyword: string | null = null
    let reason: string | null = null
    server.use(
      http.get('/api/admin/users/excel', ({ request }) => {
        keyword = new URL(request.url).searchParams.get('keyword')
        reason = request.headers.get('x-access-reason')
        return HttpResponse.arrayBuffer(new ArrayBuffer(4))
      }),
    )
    const user = userEvent.setup()
    renderWithProviders(<UserAdminPage />)

    await user.type(await screen.findByLabelText('검색어'), '김')
    await user.click(screen.getByRole('button', { name: /조회/ }))
    await user.click(screen.getByRole('button', { name: /엑셀/ }))
    const dialog = await screen.findByRole('dialog')
    await user.type(within(dialog).getByLabelText(/^다운로드 사유/), '감사 대응')
    await user.click(within(dialog).getByRole('button', { name: '다운로드' }))

    await waitFor(() => expect(reason).toBe(encodeURIComponent('감사 대응')))
    expect(keyword).toBe('김')
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  })
})
