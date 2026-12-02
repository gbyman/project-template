import { useCallback, useEffect, useRef, useState } from 'react'
import { toApiError } from '@/shared/api/client'
import { streamSse } from '@/shared/api/stream'
import type { ApiError } from '@/shared/api/types'

export type StreamStatus = 'idle' | 'streaming' | 'done' | 'error' | 'stopped'

/**
 * 스트림 응답(SSE)을 화면 상태로 관리한다.
 *
 *   const { text, status, error, start, stop } = useSseStream()
 *   start('/api/assistant/chat', { prompt })
 *
 * - start: 진행 중 스트림이 있으면 중지하고 새로 시작 (text 초기화)
 * - stop: 중지 → status 'stopped' (받은 text 는 유지)
 * - 화면을 떠나면(언마운트) 자동 중지 → 서버도 생성을 멈춘다
 * 스트림은 캐시할 서버 상태가 아니라 사용자 동작이므로 TanStack Query 대신 이 훅을 쓴다.
 */
export function useSseStream() {
  const [text, setText] = useState('')
  const [status, setStatus] = useState<StreamStatus>('idle')
  const [error, setError] = useState<ApiError | null>(null)
  const controllerRef = useRef<AbortController | null>(null)

  const stop = useCallback(() => {
    if (!controllerRef.current) return
    controllerRef.current.abort()
    controllerRef.current = null
    setStatus('stopped')
  }, [])

  const start = useCallback(async (path: string, body: unknown) => {
    controllerRef.current?.abort()
    const controller = new AbortController()
    controllerRef.current = controller
    const isCurrent = () => controllerRef.current === controller

    setText('')
    setError(null)
    setStatus('streaming')
    try {
      await streamSse(path, body, {
        signal: controller.signal,
        onDelta: (delta) => {
          if (isCurrent()) setText((prev) => prev + delta)
        },
      })
      if (isCurrent()) setStatus('done')
    } catch (e) {
      // 중지(stop/새 start/언마운트)로 생긴 AbortError 는 이미 상태가 정리됨
      if (controller.signal.aborted || !isCurrent()) return
      setError(toApiError(e))
      setStatus('error')
    } finally {
      if (isCurrent()) controllerRef.current = null
    }
  }, [])

  // 화면을 떠나면 진행 중 스트림 중지 (ref 객체를 잡아 두어 cleanup 시점의 current 를 읽는다)
  useEffect(() => {
    const ref = controllerRef
    return () => ref.current?.abort()
  }, [])

  return { text, status, error, start, stop }
}
