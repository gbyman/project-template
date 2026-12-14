import { act, renderHook } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { IdleTimeoutDialog } from '@/shared/components/IdleTimeoutDialog'
import { renderWithProviders } from '@/test/render'
import { IDLE_ACTIVITY_STORAGE_KEY, useIdleTimeout } from './useIdleTimeout'

describe('useIdleTimeout', () => {
  afterEach(() => {
    vi.useRealTimers()
    localStorage.clear()
  })

  /** 한 탭만 쓰고 다른 탭을 놔둬도, 놔둔 탭이 만료되어 모든 탭을 로그아웃시키면 안 된다 */
  it('activity in another tab keeps this tab alive', () => {
    vi.useFakeTimers()
    const onTimeout = vi.fn()
    const { result } = renderHook(() =>
      useIdleTimeout({ enabled: true, timeoutMs: 10_000, warningMs: 3_000, onTimeout }),
    )

    for (let i = 0; i < 5; i++) {
      act(() => {
        vi.advanceTimersByTime(5_000)
        localStorage.setItem(IDLE_ACTIVITY_STORAGE_KEY, String(Date.now())) // 다른 탭의 활동
      })
    }
    act(() => {
      vi.advanceTimersByTime(5_000)
    })
    expect(result.current.warningOpen).toBe(false)
    expect(onTimeout).not.toHaveBeenCalled()
  })

  it('closes this tab\'s warning when another tab extends the session', () => {
    vi.useFakeTimers()
    const onTimeout = vi.fn()
    const { result } = renderHook(() =>
      useIdleTimeout({ enabled: true, timeoutMs: 10_000, warningMs: 3_000, onTimeout }),
    )
    act(() => {
      vi.advanceTimersByTime(8_000)
    })
    expect(result.current.warningOpen).toBe(true)

    act(() => {
      localStorage.setItem(IDLE_ACTIVITY_STORAGE_KEY, String(Date.now()))
      vi.advanceTimersByTime(1_000)
    })
    expect(result.current.warningOpen).toBe(false)
  })

  it('extend() records activity for the other tabs', () => {
    vi.useFakeTimers()
    const { result } = renderHook(() =>
      useIdleTimeout({ enabled: true, timeoutMs: 10_000, warningMs: 3_000, onTimeout: vi.fn() }),
    )
    act(() => {
      vi.advanceTimersByTime(8_000)
      result.current.extend()
    })
    expect(Number(localStorage.getItem(IDLE_ACTIVITY_STORAGE_KEY))).toBe(Date.now())
  })

  it('opens warning before timeout, counts down, and triggers onTimeout', () => {
    vi.useFakeTimers()
    const onTimeout = vi.fn()

    const { result } = renderHook(() =>
      useIdleTimeout({ enabled: true, timeoutMs: 10_000, warningMs: 3_000, onTimeout }),
    )

    expect(result.current.warningOpen).toBe(false)

    act(() => {
      vi.advanceTimersByTime(7_000)
    })
    expect(result.current.warningOpen).toBe(true)
    expect(result.current.remainingSeconds).toBe(3)
    expect(onTimeout).not.toHaveBeenCalled()

    act(() => {
      vi.advanceTimersByTime(1_000)
    })
    expect(result.current.remainingSeconds).toBe(2)

    act(() => {
      vi.advanceTimersByTime(2_000)
    })
    expect(onTimeout).toHaveBeenCalledOnce()
    expect(result.current.warningOpen).toBe(false)
  })

  it('resets timer on user activity before warning, and requires extend() during warning', () => {
    vi.useFakeTimers()
    const onTimeout = vi.fn()

    const { result } = renderHook(() =>
      useIdleTimeout({ enabled: true, timeoutMs: 10_000, warningMs: 3_000, onTimeout }),
    )

    // 5초 후 활동 → 타이머 리셋
    act(() => {
      vi.advanceTimersByTime(5_000)
      window.dispatchEvent(new Event('keydown'))
    })

    // 원래라면 7초(추가 2초)에 경고가 떠야 하지만 리셋되어 아직 안 뜬다
    act(() => {
      vi.advanceTimersByTime(4_000)
    })
    expect(result.current.warningOpen).toBe(false)

    // 리셋 기준 7초 도달 → 경고 표시
    act(() => {
      vi.advanceTimersByTime(3_000)
    })
    expect(result.current.warningOpen).toBe(true)

    // 경고 표시 중 단순 마우스 이동으로는 닫히지 않는다
    act(() => {
      window.dispatchEvent(new Event('mousemove'))
    })
    expect(result.current.warningOpen).toBe(true)

    // 명시적 extend() 호출 시 닫히고 다시 카운트
    act(() => {
      result.current.extend()
    })
    expect(result.current.warningOpen).toBe(false)

    act(() => {
      vi.advanceTimersByTime(6_000)
    })
    expect(result.current.warningOpen).toBe(false)
    expect(onTimeout).not.toHaveBeenCalled()
  })

  it('does nothing while disabled', () => {
    vi.useFakeTimers()
    const onTimeout = vi.fn()

    const { result } = renderHook(() =>
      useIdleTimeout({ enabled: false, timeoutMs: 5_000, warningMs: 2_000, onTimeout }),
    )

    act(() => {
      vi.advanceTimersByTime(10_000)
    })
    expect(result.current.warningOpen).toBe(false)
    expect(onTimeout).not.toHaveBeenCalled()
  })

  /** Esc 는 "닫기"일 뿐 - 로그아웃시키면 안 된다 (작성 중 내용 손실) */
  it('IdleTimeoutDialog Esc neither logs out nor extends', async () => {
    const onExtend = vi.fn()
    const onLogout = vi.fn()
    renderWithProviders(<IdleTimeoutDialog open remainingSeconds={42} onExtend={onExtend} onLogout={onLogout} />)
    await userEvent.keyboard('{Escape}')
    expect(onLogout).not.toHaveBeenCalled()
    expect(onExtend).not.toHaveBeenCalled()
  })
})
