import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { fail, ok, server } from '@/test/server'
import { testAdmin, testUser } from '@/test/render'
import { login, logout, restoreSession } from './api'
import { isAdmin, useAuthStore } from '@/shared/auth/authStore'

describe('auth api', () => {
  it('login stores access token and user', async () => {
    let body: unknown
    server.use(
      http.post('/api/auth/login', async ({ request }) => {
        body = await request.json()
        return ok({ accessToken: 'tok', expiresIn: 1800, user: testUser })
      }),
    )

    await expect(login('user', 'User1234!')).resolves.toEqual(testUser)
    expect(body).toEqual({ loginId: 'user', password: 'User1234!' })
    expect(useAuthStore.getState()).toMatchObject({ accessToken: 'tok', user: testUser, status: 'authenticated' })
  })

  it('login failure keeps the user anonymous', async () => {
    useAuthStore.getState().clear()
    server.use(http.post('/api/auth/login', () => fail(401, 'A003', '아이디 또는 비밀번호가 올바르지 않습니다.')))

    await expect(login('user', 'wrong')).rejects.toMatchObject({ code: 'A003' })
    expect(useAuthStore.getState().status).toBe('anonymous')
  })

  it('logout clears the session even when the server call fails', async () => {
    useAuthStore.getState().setSession('tok', testUser)
    server.use(http.post('/api/auth/logout', () => HttpResponse.error()))

    await expect(logout()).rejects.toBeDefined()
    expect(useAuthStore.getState()).toMatchObject({ accessToken: null, status: 'anonymous' })
  })

  it('restoreSession recovers from refresh cookie', async () => {
    server.use(http.post('/api/auth/refresh', () => ok({ accessToken: 'restored', expiresIn: 1800, user: testUser })))

    await restoreSession()
    expect(useAuthStore.getState()).toMatchObject({ accessToken: 'restored', status: 'authenticated' })
  })

  it('restoreSession settles to anonymous without throwing', async () => {
    server.use(http.post('/api/auth/refresh', () => fail(401, 'A002', '세션이 만료되었습니다.')))

    await expect(restoreSession()).resolves.toBeUndefined()
    expect(useAuthStore.getState().status).toBe('anonymous')
  })
})

describe('restoreSession transient failures', () => {
  const restored = () => ok({ accessToken: 'restored', expiresIn: 1800, user: testUser })

  it('retries a transient refresh failure instead of logging out', async () => {
    let calls = 0
    server.use(http.post('/api/auth/refresh', () => (++calls === 1 ? fail(503, 'HTTP_503', '점검 중') : restored())))

    await restoreSession({ retryDelaysMs: [0] })
    expect(calls).toBe(2)
    expect(useAuthStore.getState()).toMatchObject({ accessToken: 'restored', status: 'authenticated' })
  })

  it('settles to anonymous after the retries run out', async () => {
    let calls = 0
    server.use(
      http.post('/api/auth/refresh', () => {
        calls++
        return HttpResponse.error()
      }),
    )

    await restoreSession({ retryDelaysMs: [0, 0] })
    expect(calls).toBe(3)
    expect(useAuthStore.getState().status).toBe('anonymous')
  })

  it('does not retry a rejected refresh token', async () => {
    let calls = 0
    server.use(
      http.post('/api/auth/refresh', () => {
        calls++
        return fail(401, 'A002', '세션이 만료되었습니다.')
      }),
    )

    await restoreSession({ retryDelaysMs: [0, 0] })
    expect(calls).toBe(1)
    expect(useAuthStore.getState().status).toBe('anonymous')
  })
})

describe('isAdmin', () => {
  it('is true only for ADMIN role', () => {
    expect(isAdmin(testAdmin)).toBe(true)
    expect(isAdmin(testUser)).toBe(false)
    expect(isAdmin(null)).toBe(false)
  })
})

describe('explicit logout and session restore', () => {
  const restored = () => ok({ accessToken: 'restored', expiresIn: 1800, user: testUser })

  it('does not revive the session from the refresh cookie after a logout whose server call failed', async () => {
    // 공용 PC: 네트워크 장애로 서버가 refresh cookie 를 폐기하지 못했어도 다음 사람의 새로고침이 이전 세션을 살리면 안 된다
    useAuthStore.getState().setSession('tok', testUser)
    let refreshCalls = 0
    server.use(
      http.post('/api/auth/logout', () => HttpResponse.error()),
      http.post('/api/auth/refresh', () => {
        refreshCalls++
        return restored()
      }),
    )
    await expect(logout()).rejects.toBeDefined()

    await restoreSession({ retryDelaysMs: [] })
    expect(refreshCalls).toBe(0)
    expect(useAuthStore.getState().status).toBe('anonymous')
  })

  it('restores again after the next successful login', async () => {
    server.use(
      http.post('/api/auth/logout', () => ok(null)),
      http.post('/api/auth/login', () => ok({ accessToken: 'tok', expiresIn: 1800, user: testUser })),
      http.post('/api/auth/refresh', () => restored()),
    )
    await logout()
    await login('user', 'User1234!')
    useAuthStore.getState().clear()

    await restoreSession({ retryDelaysMs: [] })
    expect(useAuthStore.getState()).toMatchObject({ accessToken: 'restored', status: 'authenticated' })
  })
})
