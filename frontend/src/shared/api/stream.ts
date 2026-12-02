import { env } from '@/shared/config/env'
import { newTraceId } from '@/shared/lib/utils'
import { useAuthStore } from '@/features/auth/authStore'
import { refreshAccessToken } from './client'
import { ApiError, type ApiResponse } from './types'

/**
 * 스트림 응답(SSE) 클라이언트 - 백엔드 `SseStream.stream(...)` 과 짝.
 *
 *   await streamSse('/api/assistant/chat', { prompt }, { onDelta: (text) => ..., signal })
 *
 * 이벤트 계약: delta {text} … → done {traceId} | error {code, message, traceId}
 * - axios 는 브라우저에서 응답 본문을 스트림으로 읽을 수 없고, EventSource 는 Authorization 헤더·POST 를 못 쓴다 → fetch
 * - 시작 전 401 → refresh 후 1회 재시도 (axios 클라이언트와 같은 동작)
 * - 실패는 모두 ApiError: error 이벤트 / 시작 전 에러 응답 / NETWORK / STREAM_INTERRUPTED(중간에 끊김)
 * - signal 로 중지하면 AbortError 를 그대로 던진다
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
  let res = await send(path, body, signal)
  if (res.status === 401) {
    await refreshAccessToken() // 실패하면 세션 정리 후 ApiError 로 reject
    res = await send(path, body, signal)
  }
  if (!res.ok || !res.body) {
    throw await errorFromResponse(res)
  }

  const traceId = res.headers.get('x-trace-id') ?? undefined
  try {
    for await (const { event, data } of readEvents(res.body)) {
      if (event === 'delta') {
        onDelta((JSON.parse(data) as { text: string }).text)
      } else if (event === 'done') {
        return
      } else if (event === 'error') {
        const e = JSON.parse(data) as { code: string; message: string; traceId?: string }
        throw new ApiError({ status: res.status, code: e.code, message: e.message, traceId: e.traceId ?? traceId })
      }
    }
  } catch (e) {
    if (e instanceof ApiError || isAbortError(e)) throw e
    // 그 외(받는 중 연결 끊김, 깨진 데이터)는 아래 '중간에 끊김' 으로
  }
  throw new ApiError({ status: res.status, code: STREAM_INTERRUPTED, message: '응답이 중간에 끊겼습니다.', traceId })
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
        'X-Trace-Id': newTraceId(),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: JSON.stringify(body),
      signal,
    })
  } catch (e) {
    if (isAbortError(e)) throw e
    throw new ApiError({ status: 0, code: 'NETWORK', message: '서버에 연결할 수 없습니다.' })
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
  const headerTraceId = res.headers.get('x-trace-id') ?? undefined
  try {
    const body = (await res.json()) as ApiResponse<unknown>
    if (body.error) {
      return new ApiError({
        status: res.status,
        code: body.error.code,
        message: body.error.message,
        traceId: body.traceId ?? headerTraceId,
        fieldErrors: body.error.fieldErrors,
      })
    }
  } catch {
    /* JSON 이 아님 (프록시 502 HTML 등) */
  }
  return new ApiError({
    status: res.status,
    code: `HTTP_${res.status}`,
    message: '요청 처리 중 오류가 발생했습니다.',
    traceId: headerTraceId,
  })
}

/**
 * SSE 본문을 이벤트 단위로 읽는다. 바이트(한글)·줄·이벤트 경계가 조각 사이에 걸쳐도 된다.
 * 줄바꿈은 \n 과 \r\n 을 지원 (Spring 은 \n).
 */
async function* readEvents(stream: ReadableStream<Uint8Array>): AsyncGenerator<SseEvent> {
  const reader = stream.getReader()
  const decoder = new TextDecoder() // stream: true → 멀티바이트 문자가 잘려도 다음 조각과 합쳐 해석
  let buffer = ''
  let event = 'message'
  let data: string[] = []
  try {
    for (;;) {
      const { value, done } = await reader.read()
      buffer += done ? decoder.decode() : decoder.decode(value, { stream: true })
      let newline: number
      while ((newline = buffer.indexOf('\n')) >= 0) {
        const line = buffer.slice(0, newline).replace(/\r$/, '')
        buffer = buffer.slice(newline + 1)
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
