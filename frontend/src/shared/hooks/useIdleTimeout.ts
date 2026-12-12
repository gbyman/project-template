import { useCallback, useEffect, useRef, useState } from 'react'

const ACTIVITY_EVENTS = ['mousemove', 'mousedown', 'keydown', 'scroll', 'touchstart'] as const
const ACTIVITY_THROTTLE_MS = 1_000
const DEFAULT_TIMEOUT_MS = 30 * 60_000
const DEFAULT_WARNING_MS = 60_000

export interface UseIdleTimeoutOptions {
  /** 활성화 여부 (보통 인증된 세션일 때만 true) */
  enabled: boolean
  /** 무활동 자동 로그아웃까지의 총 시간 (기본 30분) */
  timeoutMs?: number
  /** 자동 로그아웃 전 경고 모달을 띄울 잔여 시간 (기본 60초) */
  warningMs?: number
  /** 타임아웃 도달 시 실행할 콜백 (예: logout 호출) */
  onTimeout: () => void
}

export interface IdleTimeoutState {
  /** 경고 모달 표시 여부 */
  warningOpen: boolean
  /** 자동 로그아웃까지 남은 초 */
  remainingSeconds: number
  /** 사용자가 명시적으로 세션을 연장할 때 호출 */
  extend: () => void
}

/**
 * 일정 시간 사용자 활동이 없으면 경고를 띄운 뒤 자동 로그아웃 콜백을 실행한다.
 * 경고 모달이 뜬 뒤에는 단순 마우스 이동으로 닫히지 않고 extend() 호출 시에만 연장된다.
 * 노트북 절전·백그라운드 탭으로 타이머가 지연된 경우에도 visibilitychange 시점에 만료를 즉시 반영한다.
 */
export function useIdleTimeout({
  enabled,
  timeoutMs = DEFAULT_TIMEOUT_MS,
  warningMs = DEFAULT_WARNING_MS,
  onTimeout,
}: UseIdleTimeoutOptions): IdleTimeoutState {
  const [warning, setWarning] = useState({ open: false, remainingSeconds: 0 })
  const onTimeoutRef = useRef(onTimeout)
  const resetFnRef = useRef<(() => void) | null>(null)

  useEffect(() => {
    onTimeoutRef.current = onTimeout
  }, [onTimeout])

  useEffect(() => {
    if (!enabled || timeoutMs <= 0) {
      resetFnRef.current = null
      return
    }

    let warningTimer: ReturnType<typeof setTimeout> | undefined
    let timeoutTimer: ReturnType<typeof setTimeout> | undefined
    let countdownTimer: ReturnType<typeof setInterval> | undefined
    let deadline = Date.now() + timeoutMs
    let warningActive = false
    let timedOut = false
    let lastActivityAt = Date.now()

    const clearTimers = () => {
      if (warningTimer !== undefined) clearTimeout(warningTimer)
      if (timeoutTimer !== undefined) clearTimeout(timeoutTimer)
      if (countdownTimer !== undefined) clearInterval(countdownTimer)
      warningTimer = undefined
      timeoutTimer = undefined
      countdownTimer = undefined
    }

    const triggerTimeout = () => {
      if (timedOut) return
      timedOut = true
      warningActive = false
      clearTimers()
      setWarning({ open: false, remainingSeconds: 0 })
      onTimeoutRef.current()
    }

    const openWarning = () => {
      if (timedOut) return
      const remainingMs = deadline - Date.now()
      if (remainingMs <= 0) {
        triggerTimeout()
        return
      }
      warningActive = true
      setWarning({ open: true, remainingSeconds: Math.max(1, Math.ceil(remainingMs / 1000)) })
      if (countdownTimer !== undefined) clearInterval(countdownTimer)
      countdownTimer = setInterval(() => {
        const leftMs = deadline - Date.now()
        if (leftMs <= 0) {
          triggerTimeout()
          return
        }
        setWarning({ open: true, remainingSeconds: Math.max(1, Math.ceil(leftMs / 1000)) })
      }, 1_000)
    }

    const schedule = () => {
      clearTimers()
      timedOut = false
      warningActive = false
      deadline = Date.now() + timeoutMs

      const effectiveWarningMs = Math.min(Math.max(0, warningMs), timeoutMs)
      const warnDelay = Math.max(0, timeoutMs - effectiveWarningMs)

      if (effectiveWarningMs > 0) {
        warningTimer = setTimeout(openWarning, warnDelay)
      }
      timeoutTimer = setTimeout(triggerTimeout, timeoutMs)
    }

    const reset = () => {
      lastActivityAt = Date.now()
      setWarning({ open: false, remainingSeconds: 0 })
      schedule()
    }

    resetFnRef.current = reset

    const onActivity = () => {
      if (warningActive || timedOut) return
      const now = Date.now()
      if (now - lastActivityAt < ACTIVITY_THROTTLE_MS) return
      lastActivityAt = now
      schedule()
    }

    const onVisibilityChange = () => {
      if (document.visibilityState !== 'visible' || timedOut) return
      const remainingMs = deadline - Date.now()
      if (remainingMs <= 0) {
        triggerTimeout()
      } else if (warningMs > 0 && remainingMs <= warningMs && !warningActive) {
        openWarning()
      }
    }

    schedule()
    for (const eventName of ACTIVITY_EVENTS) {
      window.addEventListener(eventName, onActivity, { passive: true })
    }
    document.addEventListener('visibilitychange', onVisibilityChange)

    return () => {
      clearTimers()
      resetFnRef.current = null
      for (const eventName of ACTIVITY_EVENTS) {
        window.removeEventListener(eventName, onActivity)
      }
      document.removeEventListener('visibilitychange', onVisibilityChange)
    }
  }, [enabled, timeoutMs, warningMs])

  const extend = useCallback(() => {
    resetFnRef.current?.()
  }, [])

  return {
    warningOpen: enabled && warning.open,
    remainingSeconds: enabled ? warning.remainingSeconds : 0,
    extend,
  }
}
