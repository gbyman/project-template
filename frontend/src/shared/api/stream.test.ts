import { http as mock, HttpResponse } from 'msw'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { waitFor } from '@testing-library/react'
import { useAuthStore } from '@/shared/auth/authStore'
import { env } from '@/shared/config/env'
import { testUser } from '@/test/render'
import { fail, ok, server } from '@/test/server'
import { controlledSse, sseEvent, sseResponse } from '@/test/sse'
import { STREAM_INTERRUPTED, streamSse } from './stream'
import { ApiError } from './types'

const PATH = '/api/stream'

/** 주어진 조각으로 응답하는 서버에서 delta 를 모은다 */
async function collect(chunks: Array<string | Uint8Array>) {
  server.use(mock.post(PATH, () => sseResponse(chunks)))
  const deltas: string[] = []
  await streamSse(PATH, { prompt: 'q' }, { onDelta: (t) => deltas.push(t) })
  return deltas
}

/** reject 되어야 하는 호출의 에러를 꺼낸다 */
async function errorOf(promise: Promise<unknown>): Promise<unknown> {
  try {
    await promise
  } catch (e) {
    return e
  }
  throw new Error('expected the stream to reject')
}

const chars = (s: string) => Array.from(s)

describe('streamSse', () => {
  beforeEach(() => useAuthStore.getState().setSession('token-1', testUser))

  it('sends auth, trace and accept headers with a JSON body, and resolves on done', async () => {
    let headers!: Headers
    let body: unknown
    server.use(
      mock.post(PATH, async ({ request }) => {
        headers = request.headers
        body = await request.json()
        return sseResponse([sseEvent('delta', { text: '안녕' }), sseEvent('done', { traceId: 't' })])
      }),
    )
    const deltas: string[] = []

    await streamSse(PATH, { prompt: '질문' }, { onDelta: (t) => deltas.push(t) })

    expect(deltas).toEqual(['안녕'])
    expect(body).toEqual({ prompt: '질문' })
    expect(headers.get('authorization')).toBe('Bearer token-1')
    expect(headers.get('accept')).toBe('text/event-stream, application/json')
    expect(headers.get('content-type')).toBe('application/json')
    expect(headers.get('x-trace-id')).toMatch(/^[a-f0-9]{16}$/)
  })

  it('parses events split at every character boundary', async () => {
    const all = sseEvent('delta', { text: 'A' }) + sseEvent('delta', { text: 'B' }) + sseEvent('done', {})
    expect(await collect(chars(all))).toEqual(['A', 'B'])
  })

  it('parses several events arriving in one chunk', async () => {
    const all = sseEvent('delta', { text: 'A' }) + sseEvent('delta', { text: 'B' }) + sseEvent('done', {})
    expect(await collect([all])).toEqual(['A', 'B'])
  })

  it('decodes Korean characters split across byte chunks', async () => {
    const bytes = new TextEncoder().encode(sseEvent('delta', { text: '한글' }) + sseEvent('done', {}))
    // 1바이트씩 → '한'(UTF-8 3바이트)이 여러 조각에 걸친다
    expect(await collect(Array.from(bytes, (b) => Uint8Array.of(b)))).toEqual(['한글'])
  })

  it('ignores ping comments, accepts "field: value" spacing and CRLF, joins multi-line data', async () => {
    const deltas = await collect([
      ':ping\n\n',
      ': ping\n\n',
      'event: delta\r\ndata: {"text":"공백"}\r\n\r\n',
      'event:delta\ndata:{"text":\ndata:"여러 줄"}\n\n',
      sseEvent('done', {}),
    ])
    expect(deltas).toEqual(['공백', '여러 줄'])
  })

  it('rejects with the error event as ApiError after delivering earlier deltas', async () => {
    server.use(
      mock.post(PATH, () =>
        sseResponse([
          sseEvent('delta', { text: '부분' }),
          sseEvent('error', { code: 'C999', message: '일시적인 오류가 발생했습니다.', traceId: 'err-1' }),
        ]),
      ),
    )
    const deltas: string[] = []

    const error = await errorOf(streamSse(PATH, {}, { onDelta: (t) => deltas.push(t) }))

    expect(deltas).toEqual(['부분'])
    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ code: 'C999', message: '일시적인 오류가 발생했습니다.', traceId: 'err-1' })
    // 스트림 중 오류는 HTTP 상태가 아니다 - 첫 응답의 200 을 그대로 두면 상태로 판단하는 코드가 성공으로 본다
    expect((error as ApiError).status).not.toBe(200)
  })

  it('rejects with STREAM_INTERRUPTED when the body ends without done or error', async () => {
    server.use(mock.post(PATH, () => sseResponse([sseEvent('delta', { text: '부분' })])))

    const error = await errorOf(streamSse(PATH, {}, { onDelta: () => {} }))

    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ code: STREAM_INTERRUPTED, message: '응답이 중간에 끊겼습니다.', traceId: 'sse-trace' })
  })

  it('refreshes the token once on 401 before streaming and retries', async () => {
    useAuthStore.getState().setSession('expired', testUser)
    let refreshCalls = 0
    server.use(
      mock.post(PATH, ({ request }) =>
        request.headers.get('authorization') === 'Bearer fresh'
          ? sseResponse([sseEvent('delta', { text: 'ok' }), sseEvent('done', {})])
          : fail(401, 'A002', '인증이 만료되었습니다.'),
      ),
      mock.post('/api/auth/refresh', () => {
        refreshCalls++
        return ok({ accessToken: 'fresh', expiresIn: 1800, user: testUser })
      }),
    )
    const deltas: string[] = []

    await streamSse(PATH, {}, { onDelta: (t) => deltas.push(t) })

    expect(deltas).toEqual(['ok'])
    expect(refreshCalls).toBe(1)
    expect(useAuthStore.getState().accessToken).toBe('fresh')
  })

  /** 다른 요청이 이미 갱신했으면(보낸 토큰 ≠ 지금 토큰) refresh token 을 또 회전하지 않고 새 토큰으로 다시 보낸다 */
  it('retries with a token refreshed meanwhile instead of refreshing again', async () => {
    useAuthStore.getState().setSession('expired', testUser)
    let refreshCalls = 0
    server.use(
      mock.post(PATH, ({ request }) => {
        if (request.headers.get('authorization') === 'Bearer fresh') {
          return sseResponse([sseEvent('delta', { text: 'ok' }), sseEvent('done', {})])
        }
        useAuthStore.getState().setSession('fresh', testUser, { refresh: true }) // 그 사이 다른 요청이 갱신
        return fail(401, 'A002', '인증이 만료되었습니다.')
      }),
      mock.post('/api/auth/refresh', () => {
        refreshCalls++
        return ok({ accessToken: 'other', expiresIn: 1800, user: testUser })
      }),
    )
    const deltas: string[] = []

    await streamSse(PATH, {}, { onDelta: (t) => deltas.push(t) })

    expect(deltas).toEqual(['ok'])
    expect(refreshCalls).toBe(0)
  })

  it('releases the first 401 response body before resending', async () => {
    useAuthStore.getState().setSession('expired', testUser)
    server.use(
      mock.post(PATH, ({ request }) =>
        request.headers.get('authorization') === 'Bearer fresh'
          ? sseResponse([sseEvent('done', {})])
          : fail(401, 'A002', '인증이 만료되었습니다.'),
      ),
      mock.post('/api/auth/refresh', () => ok({ accessToken: 'fresh', expiresIn: 1800, user: testUser })),
    )
    const cancel = vi.spyOn(ReadableStream.prototype, 'cancel')
    try {
      await streamSse(PATH, {}, { onDelta: () => {} })
      expect(cancel).toHaveBeenCalled()
    } finally {
      cancel.mockRestore()
    }
  })

  it('does not retry more than once when 401 persists after refresh', async () => {
    let streamCalls = 0
    let refreshCalls = 0
    server.use(
      mock.post(PATH, () => {
        streamCalls++
        return fail(401, 'A001', '인증이 필요합니다.')
      }),
      mock.post('/api/auth/refresh', () => {
        refreshCalls++
        return ok({ accessToken: 'fresh', expiresIn: 1800, user: testUser })
      }),
    )

    const error = await errorOf(streamSse(PATH, {}, { onDelta: () => {} }))

    expect(error).toMatchObject({ status: 401, code: 'A001' })
    expect(streamCalls).toBe(2)
    expect(refreshCalls).toBe(1)
  })

  it('clears the session when refresh fails', async () => {
    server.use(
      mock.post(PATH, () => fail(401, 'A002', '인증이 만료되었습니다.')),
      mock.post('/api/auth/refresh', () => fail(401, 'A004', '다시 로그인해 주세요.')),
    )

    const error = await errorOf(streamSse(PATH, {}, { onDelta: () => {} }))

    expect(error).toMatchObject({ code: 'A004' })
    expect(useAuthStore.getState().status).toBe('anonymous')
  })

  it('marks the session as needing a password change on a pre-stream A103', async () => {
    server.use(mock.post(PATH, () => fail(403, 'A103', '비밀번호를 변경해야 합니다.')))

    const error = await errorOf(streamSse(PATH, {}, { onDelta: () => {} }))

    expect(error).toMatchObject({ code: 'A103' })
    expect(useAuthStore.getState().user?.passwordChangeRequired).toBe(true)
  })

  it('maps a pre-stream 400 ApiResponse to ApiError with fieldErrors', async () => {
    server.use(
      mock.post(PATH, () =>
        fail(400, 'C001', '입력값이 올바르지 않습니다.', [{ field: 'prompt', reason: '공백일 수 없습니다' }]),
      ),
    )

    const error = await errorOf(streamSse(PATH, {}, { onDelta: () => {} }))

    expect(error).toMatchObject({ status: 400, code: 'C001', traceId: 'err-trace' })
    expect((error as ApiError).fieldErrors).toEqual([{ field: 'prompt', reason: '공백일 수 없습니다' }])
  })

  it('maps a non-JSON error response (e.g. proxy 502 page) to HTTP_502', async () => {
    server.use(
      mock.post(
        PATH,
        () => new HttpResponse('<html>Bad Gateway</html>', { status: 502, headers: { 'Content-Type': 'text/html' } }),
      ),
    )

    expect(await errorOf(streamSse(PATH, {}, { onDelta: () => {} }))).toMatchObject({ status: 502, code: 'HTTP_502' })
  })

  it('rejects with NETWORK when the server cannot be reached', async () => {
    server.use(mock.post(PATH, () => HttpResponse.error()))

    expect(await errorOf(streamSse(PATH, {}, { onDelta: () => {} }))).toMatchObject({ code: 'NETWORK' })
  })

  it('rejects with AbortError and closes the request when aborted mid-stream', async () => {
    const sse = controlledSse()
    let serverSawAbort = false
    server.use(
      mock.post(PATH, ({ request }) => {
        request.signal.addEventListener('abort', () => {
          serverSawAbort = true
        })
        return sse.response()
      }),
    )
    const controller = new AbortController()
    const deltas: string[] = []
    const promise = streamSse(PATH, {}, { onDelta: (t) => deltas.push(t), signal: controller.signal })

    sse.push(sseEvent('delta', { text: '첫' }))
    await waitFor(() => expect(deltas).toEqual(['첫']))
    controller.abort()

    expect(await errorOf(promise)).toMatchObject({ name: 'AbortError' })
    await waitFor(() => expect(serverSawAbort).toBe(true))
  })

  it('accepts CR-only line endings (SSE spec allows CR, LF and CRLF)', async () => {
    expect(await collect(['event:delta\rdata:{"text":"가"}\r\r', 'event:done\rdata:{}\r\r'])).toEqual(['가'])
  })

  it('treats a CRLF split across chunks as one line break', async () => {
    expect(
      await collect(['event:delta\r', '\ndata:{"text":"나"}\r', '\n\r', '\n' + sseEvent('done', {})]),
    ).toEqual(['나'])
  })

  it.each([
    ['delta without text', sseEvent('delta', {})],
    ['delta with non-string text', sseEvent('delta', { text: 1 })],
    ['done that is not JSON', 'event:done\ndata:invalid\n\n'],
    ['error without code', sseEvent('error', { message: 'x' })],
  ])('rejects with STREAM_INTERRUPTED on a malformed payload: %s', async (_, chunk) => {
    server.use(mock.post(PATH, () => sseResponse([chunk])))
    const deltas: string[] = []

    const error = await errorOf(streamSse(PATH, {}, { onDelta: (t) => deltas.push(t) }))

    expect(error).toMatchObject({ code: STREAM_INTERRUPTED })
    expect(deltas).toEqual([])
  })

  it('rejects with AbortError when stopped while reading an error response body', async () => {
    let served = false
    server.use(
      mock.post(PATH, () => {
        served = true
        // 프록시가 502 헤더와 본문 일부만 보내고 멈춘 상황
        const body = new ReadableStream<Uint8Array>({
          start: (c) => c.enqueue(new TextEncoder().encode('{"success":false,')),
        })
        return new HttpResponse(body, { status: 502, headers: { 'Content-Type': 'application/json' } })
      }),
    )
    const controller = new AbortController()
    const promise = streamSse(PATH, {}, { onDelta: () => {}, signal: controller.signal })

    await waitFor(() => expect(served).toBe(true))
    await new Promise((resolve) => setTimeout(resolve, 20)) // 응답 헤더 수신 → 본문 읽는 중
    controller.abort()

    expect(await errorOf(promise)).toMatchObject({ name: 'AbortError' })
  })

  it('rejects with the abort reason when stopped with a custom reason mid-stream', async () => {
    const sse = controlledSse()
    server.use(mock.post(PATH, () => sse.response()))
    const controller = new AbortController()
    const deltas: string[] = []
    const promise = streamSse(PATH, {}, { onDelta: (t) => deltas.push(t), signal: controller.signal })
    sse.push(sseEvent('delta', { text: '첫' }))
    await waitFor(() => expect(deltas).toEqual(['첫']))

    const reason = new Error('사용자 취소')
    controller.abort(reason)

    expect(await errorOf(promise)).toBe(reason)
  })

  it('rejects with the abort reason when aborted with a custom reason before connecting', async () => {
    server.use(mock.post(PATH, () => sseResponse([sseEvent('done', {})])))
    const reason = new Error('사용자 취소')

    expect(await errorOf(streamSse(PATH, {}, { onDelta: () => {}, signal: AbortSignal.abort(reason) }))).toBe(reason)
  })

  it('rethrows an error thrown by onDelta instead of hiding it as STREAM_INTERRUPTED', async () => {
    server.use(mock.post(PATH, () => sseResponse([sseEvent('delta', { text: 'x' }), sseEvent('done', {})])))
    const bug = new TypeError('화면 코드 버그')

    expect(
      await errorOf(
        streamSse(PATH, {}, {
          onDelta: () => {
            throw bug
          },
        }),
      ),
    ).toBe(bug)
  })

  describe('joins API_BASE_URL and path like the axios client', () => {
    const original = env.apiBaseUrl
    afterEach(() => Object.assign(env, { apiBaseUrl: original }))

    /** 실제로 요청이 간 URL */
    async function requestedUrl(apiBaseUrl: string) {
      Object.assign(env, { apiBaseUrl })
      let url = ''
      server.use(
        mock.post('*', ({ request }) => {
          url = request.url
          return sseResponse([sseEvent('done', { traceId: 't' })])
        }),
      )
      await streamSse(PATH, {}, { onDelta: () => {} })
      return url
    }

    it('does not double the slash when the base URL ends with "/"', async () => {
      expect(await requestedUrl('http://api.test/')).toBe('http://api.test/api/stream')
    })

    it('keeps a base path prefix', async () => {
      expect(await requestedUrl('http://api.test/backend/')).toBe('http://api.test/backend/api/stream')
    })

    it('stays same-origin for a "/" base instead of becoming a protocol-relative URL to another host', async () => {
      expect(await requestedUrl('/')).toBe(`${window.location.origin}/api/stream`)
    })
  })
})
