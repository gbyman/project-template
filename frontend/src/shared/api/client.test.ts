import { CanceledError } from 'axios'
import { AxiosError, AxiosHeaders } from 'axios'
import { http as mock, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { useAuthStore } from '@/shared/auth/authStore'
import { fail, ok, server } from '@/test/server'
import { testAdmin, testUser } from '@/test/render'
import { api, http, postWithoutToken, refreshAccessToken, toApiError } from './client'
import { ApiError, DEFAULT_ERROR_MESSAGE } from './types'

function axiosError(status: number, data: unknown) {
  const headers = new AxiosHeaders({ 'x-trace-id': 'hdr-trace' })
  return new AxiosError('fail', 'ERR', undefined, undefined, {
    status,
    statusText: '',
    data,
    headers,
    config: { headers },
  })
}

const tokenResponse = (accessToken: string) => ok({ accessToken, expiresIn: 1800, user: testUser })

describe('toApiError', () => {
  it('maps backend ApiResponse error body', () => {
    const e = toApiError(
      axiosError(400, {
        success: false,
        error: { code: 'C001', message: '입력값이 올바르지 않습니다.', fieldErrors: [{ field: 'title', reason: '필수' }] },
        traceId: 'abc123',
      }),
    )
    expect(e).toBeInstanceOf(ApiError)
    expect(e.code).toBe('C001')
    expect(e.status).toBe(400)
    expect(e.traceId).toBe('abc123')
    expect(e.fieldErrors[0].field).toBe('title')
    expect(e.displayMessage).toContain('abc123')
  })

  it('falls back to HTTP status when body is not ApiResponse', () => {
    const e = toApiError(axiosError(502, '<html>Bad Gateway</html>'))
    expect(e.code).toBe('HTTP_502')
    expect(e.traceId).toBe('hdr-trace')
  })

  it('maps timeout and network errors', () => {
    expect(toApiError(new AxiosError('timeout', 'ECONNABORTED')).code).toBe('TIMEOUT')
    expect(toApiError(new AxiosError('down', 'ERR_NETWORK')).code).toBe('NETWORK')
  })

  /** 사용자가 취소한 요청(AbortController)은 "서버에 연결할 수 없습니다"가 아니다 */
  it('maps a cancelled request to CANCELED, not NETWORK', () => {
    expect(toApiError(new CanceledError())).toMatchObject({ status: 0, code: 'CANCELED' })
  })

  it('returns ApiError as-is and wraps unknown errors', () => {
    const original = new ApiError({ status: 409, code: 'X', message: 'dup' })
    expect(toApiError(original)).toBe(original)
    // JS 예외 메시지("Cannot read properties of undefined ...")를 사용자에게 보이지 않는다
    expect(toApiError(new Error('boom'))).toMatchObject({ code: 'UNKNOWN', message: DEFAULT_ERROR_MESSAGE })
  })
})

describe('ApiError.displayMessage', () => {
  it('omits inquiry code when traceId is absent', () => {
    expect(new ApiError({ status: 0, code: 'NETWORK', message: '연결 실패' }).displayMessage).toBe('연결 실패')
  })
})

describe('http request interceptor', () => {
  it('sends X-Trace-Id and Bearer token when logged in', async () => {
    useAuthStore.getState().setSession('token-1', testUser)
    let headers: Headers | undefined
    server.use(
      mock.get('/api/ping', ({ request }) => {
        headers = request.headers
        return ok('pong')
      }),
    )

    await expect(api.get<string>('/api/ping')).resolves.toBe('pong')
    // BE TraceIdFilter 규칙: 영숫자 8~64자
    expect(headers?.get('x-trace-id')).toMatch(/^[a-zA-Z0-9]{8,64}$/)
    expect(headers?.get('authorization')).toBe('Bearer token-1')
  })

  it('omits Authorization when anonymous', async () => {
    let auth: string | null = 'unset'
    server.use(
      mock.get('/api/ping', ({ request }) => {
        auth = request.headers.get('authorization')
        return ok('pong')
      }),
    )
    await api.get('/api/ping')
    expect(auth).toBeNull()
  })
})

describe('http 401 handling (token refresh)', () => {
  beforeEach(() => {
    useAuthStore.getState().setSession('expired', testUser)
  })

  /** 만료 토큰이면 401, 새 토큰이면 200 을 주는 보호 API */
  function protectedEndpoint(path: string) {
    return mock.get(path, ({ request }) =>
      request.headers.get('authorization') === 'Bearer fresh' ? ok(path) : fail(401, 'A001', '인증이 필요합니다.'),
    )
  }

  it('refreshes once and retries the original request', async () => {
    let refreshCalls = 0
    server.use(
      protectedEndpoint('/api/me'),
      mock.post('/api/auth/refresh', () => {
        refreshCalls++
        return tokenResponse('fresh')
      }),
    )

    await expect(api.get('/api/me')).resolves.toBe('/api/me')
    expect(refreshCalls).toBe(1)
    expect(useAuthStore.getState()).toMatchObject({ accessToken: 'fresh', status: 'authenticated' })
  })

  it('shares a single refresh across concurrent 401 responses', async () => {
    let refreshCalls = 0
    server.use(
      protectedEndpoint('/api/a'),
      protectedEndpoint('/api/b'),
      protectedEndpoint('/api/c'),
      mock.post('/api/auth/refresh', () => {
        refreshCalls++
        return tokenResponse('fresh')
      }),
    )

    const results = await Promise.all([api.get('/api/a'), api.get('/api/b'), api.get('/api/c')])
    expect(results).toEqual(['/api/a', '/api/b', '/api/c'])
    expect(refreshCalls).toBe(1)
  })

  it('clears the session when refresh fails', async () => {
    server.use(
      protectedEndpoint('/api/me'),
      mock.post('/api/auth/refresh', () => fail(401, 'A002', '세션이 만료되었습니다.')),
    )

    await expect(api.get('/api/me')).rejects.toMatchObject({ code: 'A002', status: 401 })
    expect(useAuthStore.getState()).toMatchObject({ accessToken: null, user: null, status: 'anonymous' })
  })

  it('keeps the session when refresh fails with a server error', async () => {
    // 배포 중 재시작 등 - refresh cookie 는 아직 유효하므로 로그인 화면으로 보내지 않는다
    server.use(
      protectedEndpoint('/api/me'),
      mock.post('/api/auth/refresh', () => fail(503, 'HTTP_503', '서비스 점검 중입니다.')),
    )

    await expect(api.get('/api/me')).rejects.toMatchObject({ status: 503 })
    expect(useAuthStore.getState()).toMatchObject({ user: testUser, status: 'authenticated' })
  })

  it('keeps the session when refresh fails with a network error', async () => {
    server.use(protectedEndpoint('/api/me'), mock.post('/api/auth/refresh', () => HttpResponse.error()))

    await expect(api.get('/api/me')).rejects.toMatchObject({ status: 0 })
    expect(useAuthStore.getState()).toMatchObject({ user: testUser, status: 'authenticated' })
  })

  it('drops a refresh result that arrives after the user logged out', async () => {
    // 401 → refresh 요청 중에 로그아웃 → 늦게 온 refresh 응답이 세션을 되살리면 안 된다 (공용 PC)
    let refreshStarted = false
    let release!: () => void
    const gate = new Promise<void>((resolve) => (release = resolve))
    server.use(
      protectedEndpoint('/api/me'),
      mock.post('/api/auth/refresh', async () => {
        refreshStarted = true
        await gate
        return tokenResponse('fresh')
      }),
    )

    const call = api.get('/api/me').catch((e: unknown) => e)
    await vi.waitFor(() => expect(refreshStarted).toBe(true))
    useAuthStore.getState().clear({ loggedOut: true })
    release()

    expect(await call).toBeInstanceOf(ApiError)
    // 늦은 응답 처리가 세션을 한 번 더 지우면 안 된다 - 로그아웃 표시(loggedOut)가 꺼진다
    expect(useAuthStore.getState()).toMatchObject({ accessToken: null, user: null, status: 'anonymous', loggedOut: true })
  })

  it('keeps a session made after logout when a stale refresh result arrives', async () => {
    let refreshStarted = false
    let release!: () => void
    const gate = new Promise<void>((resolve) => (release = resolve))
    server.use(
      protectedEndpoint('/api/me'),
      mock.post('/api/auth/refresh', async () => {
        refreshStarted = true
        await gate
        return tokenResponse('fresh')
      }),
    )

    const call = api.get('/api/me').catch((e: unknown) => e)
    await vi.waitFor(() => expect(refreshStarted).toBe(true))
    useAuthStore.getState().clear({ loggedOut: true })
    useAuthStore.getState().setSession('new-login', testAdmin) // 다른 사람이 그 사이 로그인
    release()
    await call

    expect(useAuthStore.getState()).toMatchObject({ accessToken: 'new-login', user: testAdmin, status: 'authenticated' })
  })

  it('retries with an already refreshed token instead of refreshing again', async () => {
    // A 의 401 로 이미 갱신된 뒤 B 의 401 이 늦게 오면, B 는 새 토큰으로 다시 보내기만 한다 (refresh token 을 또 회전하지 않는다)
    let refreshCalls = 0
    let releaseB!: () => void
    const gateB = new Promise<void>((resolve) => (releaseB = resolve))
    server.use(
      protectedEndpoint('/api/a'),
      mock.get('/api/b', async ({ request }) => {
        if (request.headers.get('authorization') === 'Bearer fresh') return ok('/api/b')
        await gateB
        return fail(401, 'A001', '인증이 필요합니다.')
      }),
      mock.post('/api/auth/refresh', () => {
        refreshCalls++
        return tokenResponse('fresh')
      }),
    )

    const b = api.get('/api/b')
    await expect(api.get('/api/a')).resolves.toBe('/api/a')
    releaseB()
    await expect(b).resolves.toBe('/api/b')
    expect(refreshCalls).toBe(1)
  })

  it('does not loop when the retried request is still 401', async () => {
    let refreshCalls = 0
    server.use(
      mock.get('/api/forbidden', () => fail(401, 'A001', '인증이 필요합니다.')),
      mock.post('/api/auth/refresh', () => {
        refreshCalls++
        // 재시도 방지(_retry)가 깨져도 테스트가 무한 루프로 멈추지 않고 실패하도록 2번째부터는 거절
        return refreshCalls === 1 ? tokenResponse('fresh') : fail(401, 'LOOP', 'refresh called again')
      }),
    )

    await expect(api.get('/api/forbidden')).rejects.toMatchObject({ code: 'A001' })
    expect(refreshCalls).toBe(1)
  })

  it('does not refresh or send the token for tokenless auth calls (wrong password)', async () => {
    let authorization: string | null = 'unset'
    let refreshCalls = 0
    server.use(
      mock.post('/api/auth/login', ({ request }) => {
        authorization = request.headers.get('Authorization')
        return fail(401, 'A003', '아이디 또는 비밀번호가 올바르지 않습니다.')
      }),
      mock.post('/api/auth/refresh', () => {
        refreshCalls++
        return tokenResponse('fresh')
      }),
    )

    await expect(postWithoutToken('/api/auth/login', { loginId: 'x', password: 'y' })).rejects.toMatchObject({ code: 'A003' })
    expect(refreshCalls).toBe(0)
    expect(authorization).toBeNull()
  })

  it('refreshAccessToken stores the new session', async () => {
    useAuthStore.getState().clear()
    server.use(mock.post('/api/auth/refresh', () => tokenResponse('restored')))

    await expect(refreshAccessToken()).resolves.toBe('restored')
    expect(useAuthStore.getState().user).toEqual(testUser)
  })
})

describe('http error normalization', () => {
  it('rejects with ApiError including field errors', async () => {
    server.use(
      mock.post('/api/items', () => fail(400, 'C001', '입력값이 올바르지 않습니다.', [{ field: 'title', reason: '필수' }])),
    )

    const error = await api.post('/api/items', {}).catch((e: unknown) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ status: 400, code: 'C001', traceId: 'err-trace' })
    expect((error as ApiError).fieldErrors).toEqual([{ field: 'title', reason: '필수' }])
  })

  it('parses JSON error body of blob responses (excel download)', async () => {
    server.use(mock.get('/api/items/excel', () => fail(403, 'A004', '권한이 없습니다.')))

    const error = await http.get('/api/items/excel', { responseType: 'blob' }).catch((e: unknown) => e)
    expect(error).toMatchObject({ status: 403, code: 'A004', message: '권한이 없습니다.' })
  })

  it('maps network failure to NETWORK', async () => {
    server.use(mock.get('/api/down', () => HttpResponse.error()))
    await expect(api.get('/api/down')).rejects.toMatchObject({ code: 'NETWORK', status: 0 })
  })
})

describe('password change required (A103)', () => {
  it('marks the session as needing a password change on A103', async () => {
    useAuthStore.getState().setSession('tok', testUser)
    server.use(mock.get('/api/x', () => fail(403, 'A103', '비밀번호를 변경해야 합니다.')))

    await expect(api.get('/api/x')).rejects.toMatchObject({ code: 'A103' })
    expect(useAuthStore.getState().user?.passwordChangeRequired).toBe(true)
    expect(useAuthStore.getState().accessToken).toBe('tok')
  })

  it('leaves the session alone on other 403 errors', async () => {
    useAuthStore.getState().setSession('tok', testUser)
    server.use(mock.get('/api/x', () => fail(403, 'A100', '접근 권한이 없습니다.')))

    await expect(api.get('/api/x')).rejects.toMatchObject({ code: 'A100' })
    expect(useAuthStore.getState().user?.passwordChangeRequired).toBe(false)
  })
})
