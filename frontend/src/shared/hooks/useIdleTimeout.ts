import { useCallback, useEffect, useRef, useState } from 'react'

const ACTIVITY_EVENTS = ['mousemove', 'mousedown', 'keydown', 'scroll', 'touchstart'] as const
const ACTIVITY_THROTTLE_MS = 1_000
const TICK_MS = 1_000
const DEFAULT_TIMEOUT_MS = 30 * 60_000
const DEFAULT_WARNING_MS = 60_000

/** 모든 탭이 함께 쓰는 마지막 활동 시각 (epoch ms) - 한 탭이라도 쓰고 있으면 어느 탭도 만료되지 않는다 */
export const IDLE_ACTIVITY_STORAGE_KEY = 'app.idle.lastActivity'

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

function readSharedActivity(): number {
  try {
    return Number(localStorage.getItem(IDLE_ACTIVITY_STORAGE_KEY)) || 0
  } catch {
    return 0
  }
}

function writeSharedActivity(at: number) {
  try {
    localStorage.setItem(IDLE_ACTIVITY_STORAGE_KEY, String(at))
  } catch {
    /* 저장소를 못 쓰면 이 탭의 활동만 센다 */
  }
}

/**
 * 모든 탭에서 일정 시간 사용자 활동이 없으면 경고를 띄운 뒤 자동 로그아웃 콜백을 실행한다.
 * 마지막 활동 시각을 localStorage 로 탭끼리 공유하고, 1초 ticker 하나가 남은 시간을 계산한다.
 * 경고가 뜬 뒤에는 이 탭의 단순 마우스 이동으로 닫히지 않고 extend() 나 다른 탭의 활동으로만 연장된다.
 * 백그라운드 탭에서 타이머가 늦어져도 visibilitychange 때 바로 다시 계산한다.
 */
export function useIdleTimeout({
  enabled,
  timeoutMs = DEFAULT_TIMEOUT_MS,
  warningMs = DEFAULT_WARNING_MS,
  onTimeout,
}: UseIdleTimeoutOptions): IdleTimeoutState {
  /** 경고 중이면 남은 초, 아니면 null (같은 값이면 다시 그리지 않는다) */
  const [warningSeconds, setWarningSeconds] = useState<number | null>(null)
  const onTimeoutRef = useRef(onTimeout)
  const recordActivityRef = useRef<(() => void) | null>(null)

  useEffect(() => {
    onTimeoutRef.current = onTimeout
  }, [onTimeout])

  useEffect(() => {
    if (!enabled || timeoutMs <= 0) return

    let localActivity = Date.now()
    let warning = false
    let timedOut = false
    const effectiveWarningMs = Math.min(Math.max(0, warningMs), timeoutMs)

    const tick = () => {
      if (timedOut) return
      const remainingMs = Math.max(localActivity, readSharedActivity()) + timeoutMs - Date.now()
      if (remainingMs <= 0) {
        timedOut = true
        setWarningSeconds(null)
        onTimeoutRef.current()
        return
      }
      warning = remainingMs <= effectiveWarningMs
      setWarningSeconds(warning ? Math.ceil(remainingMs / 1000) : null)
    }

    const recordActivity = () => {
      localActivity = Date.now()
      writeSharedActivity(localActivity)
      tick()
    }
    recordActivityRef.current = recordActivity

    const onActivity = () => {
      if (warning || timedOut || Date.now() - localActivity < ACTIVITY_THROTTLE_MS) return
      recordActivity()
    }
    const onVisibilityChange = () => {
      if (document.visibilityState === 'visible') tick()
    }

    recordActivity()
    const ticker = setInterval(tick, TICK_MS)
    for (const eventName of ACTIVITY_EVENTS) {
      window.addEventListener(eventName, onActivity, { passive: true })
    }
    document.addEventListener('visibilitychange', onVisibilityChange)

    return () => {
      clearInterval(ticker)
      recordActivityRef.current = null
      setWarningSeconds(null)
      for (const eventName of ACTIVITY_EVENTS) {
        window.removeEventListener(eventName, onActivity)
      }
      document.removeEventListener('visibilitychange', onVisibilityChange)
    }
  }, [enabled, timeoutMs, warningMs])

  const extend = useCallback(() => {
    recordActivityRef.current?.()
  }, [])

  return {
    warningOpen: enabled && warningSeconds !== null,
    remainingSeconds: enabled ? (warningSeconds ?? 0) : 0,
    extend,
  }
}
