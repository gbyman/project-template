import { act, renderHook } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { useIdleTimeout } from './useIdleTimeout'

describe('useIdleTimeout', () => {
  afterEach(() => {
    vi.useRealTimers()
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
})
