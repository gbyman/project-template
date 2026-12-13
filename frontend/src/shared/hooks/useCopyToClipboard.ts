import { useCallback, useEffect, useRef, useState } from 'react'
import { toast } from 'sonner'

interface Options {
  /** 복사 성공 후 copied 상태 유지 시간(ms) */
  resetMs?: number
  /** 성공 토스트 문구 (null 이면 토스트 생략) */
  successMessage?: string | null
  /** 실패 토스트 문구 (null 이면 토스트 생략) */
  errorMessage?: string | null
}

/**
 * 클립보드 복사 훅 (문의코드 traceId · 임시 비밀번호 등 원클릭 복사용).
 * Clipboard API 가 없는 HTTP 사내망에서도 execCommand 폴백으로 동작한다.
 */
export function useCopyToClipboard({
  resetMs = 2_000,
  successMessage = '클립보드에 복사했습니다.',
  errorMessage = '복사에 실패했습니다.',
}: Options = {}) {
  const [copied, setCopied] = useState(false)
  const timerRef = useRef<ReturnType<typeof setTimeout> | null>(null)

  useEffect(
    () => () => {
      if (timerRef.current) clearTimeout(timerRef.current)
    },
    [],
  )

  const copy = useCallback(
    async (text: string): Promise<boolean> => {
      try {
        if (navigator.clipboard?.writeText) {
          await navigator.clipboard.writeText(text)
        } else {
          copyFallback(text)
        }
        setCopied(true)
        if (timerRef.current) clearTimeout(timerRef.current)
        timerRef.current = setTimeout(() => setCopied(false), resetMs)
        if (successMessage) toast.success(successMessage)
        return true
      } catch {
        setCopied(false)
        if (errorMessage) toast.error(errorMessage)
        return false
      }
    },
    [resetMs, successMessage, errorMessage],
  )

  return { copied, copy }
}

function copyFallback(text: string) {
  const area = document.createElement('textarea')
  area.value = text
  area.setAttribute('readonly', '')
  area.style.position = 'fixed'
  area.style.opacity = '0'
  document.body.appendChild(area)
  area.select()
  // HTTP(비보안 컨텍스트) 사내망에서는 Clipboard API 가 없다 - 모든 브라우저에서 복사되도록 남겨 둔 대체 경로
  // eslint-disable-next-line @typescript-eslint/no-deprecated
  const ok = document.execCommand('copy')
  area.remove()
  if (!ok) throw new Error('execCommand copy failed')
}
