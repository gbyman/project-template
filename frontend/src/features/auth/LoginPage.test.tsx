import { screen } from '@testing-library/react'
import { http } from 'msw'
import { Route, Routes } from 'react-router'
import { beforeEach, describe, expect, it } from 'vitest'
import { renderWithProviders, testUser } from '@/test/render'
import { fail, ok, server } from '@/test/server'
import { useAuthStore } from '@/shared/auth/authStore'
import LoginPage from './LoginPage'

function renderLogin(state?: { from: string }) {
  return renderWithProviders(
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/" element={<p>home</p>} />
      <Route path="/items" element={<p>items</p>} />
    </Routes>,
    // MemoryRouter 의 initialEntries 는 location 객체도 받는다
    { route: { pathname: '/login', state } as unknown as string },
  )
}

describe('LoginPage', () => {
  beforeEach(() => useAuthStore.getState().clear())

  it('requires a login id before calling the server', async () => {
    const { user } = renderLogin()
    await user.click(screen.getByRole('button', { name: '로그인' }))

    expect(await screen.findByText('아이디를 입력하세요.')).toBeInTheDocument()
    expect(screen.getByLabelText('아이디')).toHaveAttribute('aria-invalid', 'true')
  })

  it('displays the server field error for an empty password', async () => {
    const reason = '비밀번호를 입력하세요.'
    let body: unknown
    server.use(
      http.post('/api/auth/login', async ({ request }) => {
        body = await request.json()
        return fail(400, 'C001', '입력값이 올바르지 않습니다.', [{ field: 'password', reason }])
      }),
    )
    const { user } = renderLogin()
    await user.type(screen.getByLabelText('아이디'), 'user')
    await user.click(screen.getByRole('button', { name: '로그인' }))

    expect(await screen.findByText(reason)).toBeInTheDocument()
    expect(screen.getByLabelText('비밀번호')).toHaveAttribute('aria-invalid', 'true')
    expect(body).toEqual({ loginId: 'user', password: '' })
  })

  it('rejects an id outside the account id format before calling the server (same rule as the backend)', async () => {
    // 아이디 칸에 잘못 친 비밀번호·개행 등은 서버로 보내지 않는다 (서버도 400 으로 거부)
    const { user } = renderLogin()
    await user.type(screen.getByLabelText('아이디'), 'Secret12!')
    await user.type(screen.getByLabelText('비밀번호'), 'whatever')
    await user.click(screen.getByRole('button', { name: '로그인' }))

    expect(await screen.findByText('아이디는 영문·숫자·._- 3~50자입니다.')).toBeInTheDocument()
  })

  it('shows the server error message on failure', async () => {
    server.use(http.post('/api/auth/login', () => fail(401, 'A003', '아이디 또는 비밀번호가 올바르지 않습니다.')))
    const { user } = renderLogin()

    await user.type(screen.getByLabelText('아이디'), 'user')
    await user.type(screen.getByLabelText('비밀번호'), 'wrong')
    await user.click(screen.getByRole('button', { name: '로그인' }))

    expect(await screen.findByText('아이디 또는 비밀번호가 올바르지 않습니다.')).toBeInTheDocument()
    expect(useAuthStore.getState().status).toBe('anonymous')
  })

  it('logs in and returns to the page the user came from', async () => {
    server.use(http.post('/api/auth/login', () => ok({ accessToken: 'tok', expiresIn: 1800, user: testUser })))
    const { user } = renderLogin({ from: '/items' })

    await user.type(screen.getByLabelText('아이디'), 'user')
    await user.type(screen.getByLabelText('비밀번호'), 'User1234!')
    await user.click(screen.getByRole('button', { name: '로그인' }))

    expect(await screen.findByText('items')).toBeInTheDocument()
    expect(useAuthStore.getState().accessToken).toBe('tok')
  })

  it('shows a spinner while the session is being restored', () => {
    useAuthStore.setState({ accessToken: null, user: null, status: 'initializing', loggedOut: false })
    renderLogin()
    expect(screen.getByRole('status', { name: 'loading' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '로그인' })).not.toBeInTheDocument()
  })

  it('redirects away when already authenticated', () => {
    useAuthStore.getState().setSession('tok', testUser)
    renderLogin()
    expect(screen.getByText('home')).toBeInTheDocument()
  })

  it('falls back to home when state.from is not a safe internal path', () => {
    useAuthStore.getState().setSession('tok', testUser)
    renderLogin({ from: '//evil.example.com' })
    expect(screen.getByText('home')).toBeInTheDocument()
  })
})
