import { screen, waitFor } from '@testing-library/react'
import { http } from 'msw'
import { Route, Routes } from 'react-router'
import { describe, expect, it, vi } from 'vitest'
import { renderWithProviders, testUser } from '@/test/render'
import { fail, ok, server } from '@/test/server'
import {
  PASSWORD_RULE_MESSAGE,
  PASSWORD_SAME_AS_CURRENT_MESSAGE,
  PASSWORD_SAME_AS_LOGIN_ID_MESSAGE,
} from '@/shared/lib/password'
import { type AuthUser, useAuthStore } from '@/shared/auth/authStore'
import PasswordChangePage from './PasswordChangePage'
import { ProtectedRoute } from './ProtectedRoute'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

const forcedUser: AuthUser = { ...testUser, loginId: 'kim12345678', passwordChangeRequired: true }

function renderPage(from?: string) {
  useAuthStore.getState().setSession('old-token', forcedUser)
  return renderWithProviders(
    <Routes>
      <Route element={<ProtectedRoute />}>
        <Route path="/password" element={<PasswordChangePage />} />
        <Route path="/notices" element={<p>notices page</p>} />
        <Route path="/" element={<p>home page</p>} />
      </Route>
    </Routes>,
    { route: { pathname: '/password', state: from ? { from } : null } },
  )
}

async function fill(user: ReturnType<typeof renderPage>['user'], current: string, next: string, confirm = next) {
  await user.type(screen.getByLabelText('현재 비밀번호'), current)
  await user.type(screen.getByLabelText('새 비밀번호'), next)
  await user.type(screen.getByLabelText('새 비밀번호 확인'), confirm)
  await user.click(screen.getByRole('button', { name: '변경' }))
}

describe('PasswordChangePage', () => {
  it('explains why the change is required', () => {
    renderPage()
    expect(screen.getByText(/새 비밀번호로 바꿔 주세요/)).toBeInTheDocument()
  })

  it('validates the new password with the shared rule', async () => {
    const { user } = renderPage()
    await fill(user, 'Current1234!', 'short')
    expect(await screen.findByText(PASSWORD_RULE_MESSAGE)).toBeInTheDocument()
  })

  it('rejects a confirmation that does not match', async () => {
    const { user } = renderPage()
    await fill(user, 'Current1234!', 'NewPass1234!', 'Different1234!')
    expect(await screen.findByText('비밀번호가 일치하지 않습니다.')).toBeInTheDocument()
  })

  it('rejects a new password equal to the login id or current password', async () => {
    const { user } = renderPage()
    await fill(user, 'Current1234!', 'kim12345678')
    expect(await screen.findByText(PASSWORD_SAME_AS_LOGIN_ID_MESSAGE)).toBeInTheDocument()

    await user.clear(screen.getByLabelText('새 비밀번호'))
    await user.clear(screen.getByLabelText('새 비밀번호 확인'))
    await user.type(screen.getByLabelText('새 비밀번호'), 'Current1234!')
    await user.type(screen.getByLabelText('새 비밀번호 확인'), 'Current1234!')
    await user.click(screen.getByRole('button', { name: '변경' }))
    expect(await screen.findByText(PASSWORD_SAME_AS_CURRENT_MESSAGE)).toBeInTheDocument()
  })

  it('shows a wrong current password next to the field', async () => {
    server.use(
      http.post('/api/auth/password', () =>
        fail(400, 'A104', '현재 비밀번호가 올바르지 않습니다.', [
          { field: 'currentPassword', reason: '현재 비밀번호가 올바르지 않습니다.' },
        ]),
      ),
    )
    const { user } = renderPage()
    await fill(user, 'Wrong1234!!', 'NewPass1234!')
    expect(await screen.findByText('현재 비밀번호가 올바르지 않습니다.')).toBeInTheDocument()
    expect(screen.getByLabelText('현재 비밀번호')).toHaveAttribute('aria-invalid', 'true')
  })

  it('returns to the original path after changing', async () => {
    let body: unknown
    server.use(
      http.post('/api/auth/password', async ({ request }) => {
        body = await request.json()
        return ok({ accessToken: 'new-token', expiresIn: 1800, user: { ...forcedUser, passwordChangeRequired: false } })
      }),
    )
    const { user } = renderPage('/notices')
    await fill(user, 'Current1234!', 'NewPass1234!')

    expect(await screen.findByText('notices page')).toBeInTheDocument()
    expect(body).toEqual({ currentPassword: 'Current1234!', newPassword: 'NewPass1234!' })
    await waitFor(() => expect(useAuthStore.getState().accessToken).toBe('new-token'))
    expect(useAuthStore.getState().user?.passwordChangeRequired).toBe(false)
  })

  it('navigates back to the previous page on voluntary password change', async () => {
    useAuthStore.getState().setSession('old-token', testUser)
    server.use(
      http.post('/api/auth/password', () =>
        ok({ accessToken: 'new-token', expiresIn: 1800, user: testUser }),
      ),
    )
    const { user } = renderWithProviders(
      <Routes>
        <Route element={<ProtectedRoute />}>
          <Route path="/notices" element={<p>notices page</p>} />
          <Route path="/password" element={<PasswordChangePage />} />
        </Route>
      </Routes>,
      {
        initialEntries: ['/notices', { pathname: '/password', state: { from: '/notices', voluntary: true } }],
        initialIndex: 1,
      },
    )
    await fill(user, 'Current1234!', 'NewPass1234!')
    expect(await screen.findByText('notices page')).toBeInTheDocument()
  })
})
