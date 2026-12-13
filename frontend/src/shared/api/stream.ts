import { env } from '@/shared/config/env'
import { newTraceId } from '@/shared/lib/utils'
import { useAuthStore } from '@/shared/auth/authStore'
import { assertCurrentSession, onApiError, refreshAccessToken } from './client'
import { ApiError, apiErrorFromBody, NETWORK_ERROR_MESSAGE, TRACE_ID_HEADER } from './types'

/**
 * 스트림 응답(SSE) 클라이언트 - 백엔드 `SseStream.stream(...)` 과 짝.
 *
 *   await streamSse('/api/stream', { prompt }, { onDelta: (text) => ..., signal })
 *
 * 이벤트 계약: delta {text} … → done {traceId} | error {code, message, traceId}
 * - axios 는 브라우저에서 응답 본문을 스트림으로 읽을 수 없고, EventSource 는 Authorization 헤더·POST 를 못 쓴다 → fetch
 * - 시작 전 401 → refresh 후 1회 재시도 (axios 클라이언트와 같은 동작)
 * - 실패는 모두 ApiError: error 이벤트 / 시작 전 에러 응답 / NETWORK / STREAM_INTERRUPTED(중간에 끊김, 계약과 다른 데이터)
 * - signal 로 중지하면 중지 사유(기본 AbortError)를 그대로 던진다
 * - onDelta 가 던진 예외는 숨기지 않고 그대로 던진다
 * 화면에서는 보통 `useSseStream` 훅을 쓴다.
 */
export interface StreamOptions {
  /** 텍스트 조각이 도착할 때마다 호출 */
  onDelta: (text: string) => void
  /** 중지용 (AbortController.signal) */
  signal?: AbortSignal
}

export const STREAM_INTERRUPTED = 'STREAM_INTERRUPTED'

interface SseEvent {
  event: string
  data: string
}

export async function streamSse(path: string, body: unknown, { onDelta, signal }: StreamOptions): Promise<void> {
  const epoch = useAuthStore.getState().sessionEpoch
  const sentToken = useAuthStore.getState().accessToken
  let res = await send(path, body, signal)
  if (res.status === 401) {
    void res.body?.cancel().catch(() => {}) // 읽지 않은 401 본문의 연결을 바로 놓는다 (정리를 기다리지는 않는다)
    assertCurrentSession(epoch)
    // 다른 요청이 이미 갱신했으면 그 토큰으로 다시 보낸다 (refresh token 을 또 회전하지 않음 - axios 쪽과 같음)
    const current = useAuthStore.getState().accessToken
    if (!current || current === sentToken) await refreshAccessToken() // 실패하면 세션 정리 후 ApiError 로 reject
    assertCurrentSession(epoch)
    res = await send(path, body, signal)
  }
  if (!res.ok || !res.body) {
    const error = await errorFromResponse(res)
    signal?.throwIfAborted() // 에러 본문을 읽다가 중지됐으면 HTTP 에러가 아니라 중지
    assertCurrentSession(epoch)
    onApiError(error)
    throw error
  }

  const traceId = res.headers.get(TRACE_ID_HEADER) ?? undefined
  try {
    for await (const { event, data } of readEvents(res.body)) {
      if (event === 'delta') {
        const text = deltaText(data)
        try {
          onDelta(text)
        } catch (e) {
          throw new CallbackError(e)
        }
      } else if (event === 'done') {
        record(data) // 형식만 확인
        return
      } else if (event === 'error') {
        const e = errorPayload(data)
        // 스트림 중 오류는 HTTP 상태가 아니다 (첫 응답은 200) - 0 으로 두어 상태로 판단하는 코드가 성공으로 보지 않게
        throw new ApiError({ status: 0, code: e.code, message: e.message, traceId: e.traceId ?? traceId })
      }
    }
  } catch (e) {
    if (e instanceof CallbackError) throw e.cause
    if (e instanceof ApiError) throw e
    signal?.throwIfAborted() // 중지: 호출자가 준 사유(기본 AbortError) 그대로
    if (isAbortError(e)) throw e
    // 그 외(받는 중 연결 끊김, 계약과 다른 데이터)는 아래 '중간에 끊김' 으로
  }
  throw new ApiError({ status: res.status, code: STREAM_INTERRUPTED, message: '응답이 중간에 끊겼습니다.', traceId })
}

/** onDelta(화면 코드)가 던진 예외 표시 - 스트림 문제(STREAM_INTERRUPTED)로 숨기지 않고 그대로 다시 던진다 */
class CallbackError {
  readonly cause: unknown
  constructor(cause: unknown) {
    this.cause = cause
  }
}

/** 이벤트 data(JSON 객체). 계약과 다르면 throw → STREAM_INTERRUPTED */
function record(data: string): Record<string, unknown> {
  const value: unknown = JSON.parse(data)
  if (typeof value !== 'object' || value === null || Array.isArray(value)) throw new Error('SSE data is not an object')
  return value as Record<string, unknown>
}

function deltaText(data: string): string {
  const { text } = record(data)
  if (typeof text !== 'string') throw new Error('delta.text is not a string')
  return text
}

function errorPayload(data: string): { code: string; message: string; traceId?: string } {
  const { code, message, traceId } = record(data)
  if (typeof code !== 'string' || typeof message !== 'string') throw new Error('error event without code/message')
  return { code, message, traceId: typeof traceId === 'string' ? traceId : undefined }
}

async function send(path: string, body: unknown, signal?: AbortSignal): Promise<Response> {
  const token = useAuthStore.getState().accessToken
  try {
    return await fetch(apiUrl(path), {
      method: 'POST',
      credentials: 'include',
      headers: {
        'Content-Type': 'application/json',
        // 시작 전 에러(400/401)는 JSON ApiResponse 로 오므로 함께 허용
        Accept: 'text/event-stream, application/json',
        [TRACE_ID_HEADER]: newTraceId(),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: JSON.stringify(body),
      signal,
    })
  } catch (e) {
    signal?.throwIfAborted()
    if (isAbortError(e)) throw e
    throw new ApiError({ status: 0, code: 'NETWORK', message: NETWORK_ERROR_MESSAGE })
  }
}

/**
 * API_BASE_URL + path. axios 의 baseURL 결합처럼 사이의 슬래시를 하나로 맞춘다.
 * 그냥 붙이면 "https://api.example.com/" → "//api/..." (방화벽 차단),
 * "/" → "//api/..." 가 호스트 "api" 를 가리키는 프로토콜 상대 URL 이 되어 토큰이 다른 곳으로 간다.
 */
function apiUrl(path: string): URL {
  const base = env.apiBaseUrl.replace(/\/+$/, '')
  return new URL(`${base}/${path.replace(/^\/+/, '')}`, window.location.href)
}

async function errorFromResponse(res: Response): Promise<ApiError> {
  // JSON 이 아니면(프록시 502 HTML 등) body 없이 HTTP 상태로
  const body: unknown = await res.json().catch(() => undefined)
  return apiErrorFromBody(res.status, body, res.headers.get(TRACE_ID_HEADER) ?? undefined)
}

const LINE_BREAK = /\r\n|\r|\n/

/**
 * SSE 본문을 이벤트 단위로 읽는다. 바이트(한글)·줄·이벤트 경계가 조각 사이에 걸쳐도 된다.
 * 줄바꿈은 SSE 표준대로 \n, \r\n, \r 모두 지원 (Spring 은 \n).
 */
async function* readEvents(stream: ReadableStream<Uint8Array>): AsyncGenerator<SseEvent> {
  const reader = stream.getReader()
  const decoder = new TextDecoder() // stream: true → 멀티바이트 문자가 잘려도 다음 조각과 합쳐 해석
  let buffer = ''
  let skipLeadingLF = false // 직전 조각이 \r 로 끝났으면 다음 조각 맨 앞 \n 은 같은 줄바꿈(\r\n)의 일부
  let event = 'message'
  let data: string[] = []
  try {
    for (;;) {
      const { value, done } = await reader.read()
      buffer += done ? decoder.decode() : decoder.decode(value, { stream: true })
      if (skipLeadingLF && buffer !== '') {
        if (buffer.startsWith('\n')) buffer = buffer.slice(1)
        skipLeadingLF = false
      }
      let lineBreak: RegExpExecArray | null
      while ((lineBreak = LINE_BREAK.exec(buffer)) !== null) {
        const line = buffer.slice(0, lineBreak.index)
        buffer = buffer.slice(lineBreak.index + lineBreak[0].length)
        if (lineBreak[0] === '\r' && buffer === '') skipLeadingLF = true
        if (line === '') {
          if (data.length > 0) yield { event, data: data.join('\n') }
          event = 'message'
          data = []
        } else if (!line.startsWith(':')) {
          // ':' 로 시작하는 줄은 주석(ping)
          const colon = line.indexOf(':')
          const field = colon < 0 ? line : line.slice(0, colon)
          const fieldValue = colon < 0 ? '' : line.slice(colon + 1).replace(/^ /, '')
          if (field === 'event') event = fieldValue
          else if (field === 'data') data.push(fieldValue)
        }
      }
      if (done) return
    }
  } finally {
    // done 이벤트로 일찍 끝나거나 에러가 나도 연결을 닫는다
    void reader.cancel().catch(() => undefined)
  }
}

function isAbortError(e: unknown): boolean {
  return typeof e === 'object' && e !== null && (e as { name?: unknown }).name === 'AbortError'
}
