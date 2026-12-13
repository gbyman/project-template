import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { fail, ok, server } from '@/test/server'
import { testAdmin, testUser } from '@/test/render'
import { api, refreshAccessToken } from '@/shared/api/client'
import { streamSse } from '@/shared/api/stream'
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

  /** 이 탭에서 로그아웃한 뒤 다른 탭이 로그인하면(로그아웃 표시가 지워짐) 이 탭도 그 세션을 따라간다 */
  it('restoreSession follows a login made in another tab after this tab logged out', async () => {
    useAuthStore.getState().clear({ loggedOut: true })
    localStorage.removeItem('auth.loggedOut')
    server.use(http.post('/api/auth/refresh', () => ok({ accessToken: 'other-tab', expiresIn: 1800, user: testUser })))

    await restoreSession()
    expect(useAuthStore.getState()).toMatchObject({ accessToken: 'other-tab', status: 'authenticated', loggedOut: false })
  })

  /** refresh 결과 사용자가 바뀌면(다른 탭에서 다른 계정 로그인) 이전 사용자로 시작한 요청은 무효 */
  it('a refresh that returns a different user starts a new session epoch', async () => {
    useAuthStore.getState().setSession('tok', testUser)
    const epoch = useAuthStore.getState().sessionEpoch
    server.use(http.post('/api/auth/refresh', () => ok({ accessToken: 'admin-tok', expiresIn: 1800, user: testAdmin })))

    await refreshAccessToken()
    expect(useAuthStore.getState().sessionEpoch).not.toBe(epoch)
  })

  it('a refresh for the same user keeps the session epoch', async () => {
    useAuthStore.getState().setSession('tok', testUser)
    const epoch = useAuthStore.getState().sessionEpoch
    server.use(http.post('/api/auth/refresh', () => ok({ accessToken: 'tok-2', expiresIn: 1800, user: testUser })))

    await refreshAccessToken()
    expect(useAuthStore.getState().sessionEpoch).toBe(epoch)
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

  function deferred() {
    let resolve!: () => void
    const promise = new Promise<void>((done) => (resolve = done))
    return { promise, resolve }
  }

  it.each([
    ['HTTP', () => api.get('/api/test/logout-race')],
    ['SSE', () => streamSse('/api/test/logout-race', {}, { onDelta: () => {} })],
  ] as const)('does not refresh when a %s request from before logout returns 401', async (_transport, request) => {
    useAuthStore.getState().setSession('tok', testUser)
    const started = deferred()
    const respond = deferred()
    let refreshCalls = 0
    server.use(
      http.all('/api/test/logout-race', async () => {
        started.resolve()
        await respond.promise
        return fail(401, 'A001', '인증이 필요합니다.')
      }),
      http.post('/api/auth/logout', () => ok(null)),
      http.post('/api/auth/refresh', () => {
        refreshCalls++
        return restored()
      }),
    )

    const result = request().catch((error: unknown) => error)
    await started.promise
    try {
      await logout()
    } finally {
      respond.resolve()
    }

    expect(await result).toMatchObject({ status: 401, code: 'SESSION_ENDED' })
    expect(refreshCalls).toBe(0)
    expect(useAuthStore.getState()).toMatchObject({ accessToken: null, status: 'anonymous', loggedOut: true })
  })

  it('clears the session immediately and logs out after the in-flight cookie refresh settles', async () => {
    useAuthStore.getState().setSession('tok', testUser)
    const started = deferred()
    const respond = deferred()
    const responses: string[] = []
    server.use(
      http.post('/api/auth/refresh', async () => {
        started.resolve()
        await respond.promise
        responses.push('refresh')
        return restored()
      }),
      http.post('/api/auth/logout', () => {
        responses.push('logout')
        return ok(null)
      }),
    )

    const refresh = refreshAccessToken().catch((error: unknown) => error)
    await started.promise
    const loggingOut = logout()
    const stateAtLogout = useAuthStore.getState().status
    respond.resolve()

    await loggingOut
    expect(await refresh).toMatchObject({ code: 'SESSION_ENDED' })
    expect(stateAtLogout).toBe('anonymous')
    expect(responses).toEqual(['refresh', 'logout'])
    expect(useAuthStore.getState()).toMatchObject({ accessToken: null, status: 'anonymous', loggedOut: true })
  })

  it('finishes the logout request before sending a new login', async () => {
    useAuthStore.getState().setSession('tok', testUser)
    const started = deferred()
    const respond = deferred()
    const responses: string[] = []
    server.use(
      http.post('/api/auth/logout', async () => {
        started.resolve()
        await respond.promise
        responses.push('logout')
        return ok(null)
      }),
      http.post('/api/auth/login', () => {
        responses.push('login')
        return ok({ accessToken: 'new-login', expiresIn: 1800, user: testAdmin })
      }),
    )

    const loggingOut = logout()
    await started.promise
    const loggingIn = login('admin', 'Admin1234!')
    respond.resolve()
    await Promise.all([loggingOut, loggingIn])

    expect(responses).toEqual(['logout', 'login'])
    expect(useAuthStore.getState()).toMatchObject({ accessToken: 'new-login', user: testAdmin, loggedOut: false })
  })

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
