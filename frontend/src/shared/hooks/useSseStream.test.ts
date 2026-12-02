import { act, renderHook, waitFor } from '@testing-library/react'
import { http as mock } from 'msw'
import { beforeEach, describe, expect, it } from 'vitest'
import { useAuthStore } from '@/features/auth/authStore'
import { testUser } from '@/test/render'
import { server } from '@/test/server'
import { controlledSse, sseEvent, sseResponse } from '@/test/sse'
import { useSseStream } from './useSseStream'

const PATH = '/api/assistant/chat'

/** 열린 채로 유지되는 스트림 + 서버가 요청을 받았는지 / 중지(abort)를 받았는지 기록 */
function holdOpenStream() {
  const sse = controlledSse()
  const seen = { started: false, aborted: false }
  server.use(
    mock.post(PATH, ({ request }) => {
      seen.started = true
      request.signal.addEventListener('abort', () => {
        seen.aborted = true
      })
      return sse.response()
    }),
  )
  return { sse, seen }
}

describe('useSseStream', () => {
  beforeEach(() => useAuthStore.getState().setSession('token', testUser))

  it('appends deltas while streaming and finishes with done', async () => {
    const { sse } = holdOpenStream()
    const { result } = renderHook(() => useSseStream())
    expect(result.current.status).toBe('idle')

    act(() => {
      void result.current.start(PATH, { prompt: 'q' })
    })
    sse.push(sseEvent('delta', { text: '안녕' }))
    await waitFor(() => expect(result.current.text).toBe('안녕'))
    expect(result.current.status).toBe('streaming')

    sse.push(sseEvent('delta', { text: '하세요' }) + sseEvent('done', {}))
    await waitFor(() => expect(result.current.status).toBe('done'))
    expect(result.current.text).toBe('안녕하세요')
    expect(result.current.error).toBeNull()
  })

  it('keeps partial text and exposes the ApiError on an error event', async () => {
    server.use(
      mock.post(PATH, () =>
        sseResponse([
          sseEvent('delta', { text: '부분' }),
          sseEvent('error', { code: 'C999', message: '일시적인 오류', traceId: 'err-1' }),
        ]),
      ),
    )
    const { result } = renderHook(() => useSseStream())

    act(() => {
      void result.current.start(PATH, {})
    })

    await waitFor(() => expect(result.current.status).toBe('error'))
    expect(result.current.text).toBe('부분')
    expect(result.current.error).toMatchObject({ code: 'C999', traceId: 'err-1' })
  })

  it('stop() aborts the request, marks stopped and keeps the text', async () => {
    const { sse, seen } = holdOpenStream()
    const { result } = renderHook(() => useSseStream())
    act(() => {
      void result.current.start(PATH, {})
    })
    sse.push(sseEvent('delta', { text: '첫' }))
    await waitFor(() => expect(result.current.text).toBe('첫'))

    act(() => result.current.stop())

    expect(result.current.status).toBe('stopped')
    await waitFor(() => expect(seen.aborted).toBe(true))
    // 중지로 생긴 AbortError 가 에러 상태로 바뀌지 않는다
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(result.current.status).toBe('stopped')
    expect(result.current.error).toBeNull()
    expect(result.current.text).toBe('첫')
  })

  it('start() while streaming aborts the previous stream and starts fresh', async () => {
    const first = controlledSse()
    let firstAborted = false
    server.use(
      mock.post(
        PATH,
        ({ request }) => {
          request.signal.addEventListener('abort', () => {
            firstAborted = true
          })
          return first.response()
        },
        { once: true },
      ),
      mock.post(PATH, () => sseResponse([sseEvent('delta', { text: '두번째' }), sseEvent('done', {})])),
    )
    const { result } = renderHook(() => useSseStream())
    act(() => {
      void result.current.start(PATH, { prompt: '1' })
    })
    first.push(sseEvent('delta', { text: '첫번째' }))
    await waitFor(() => expect(result.current.text).toBe('첫번째'))

    act(() => {
      void result.current.start(PATH, { prompt: '2' })
    })

    await waitFor(() => expect(result.current.status).toBe('done'))
    expect(result.current.text).toBe('두번째')
    await waitFor(() => expect(firstAborted).toBe(true))
  })

  it('aborts the stream on unmount', async () => {
    const { seen } = holdOpenStream()
    const { result, unmount } = renderHook(() => useSseStream())
    act(() => {
      void result.current.start(PATH, {})
    })
    await waitFor(() => expect(seen.started).toBe(true))

    unmount()

    await waitFor(() => expect(seen.aborted).toBe(true))
  })
})
