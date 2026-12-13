import { act, renderHook } from '@testing-library/react'
import { toast } from 'sonner'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { useCopyToClipboard } from './useCopyToClipboard'

vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn() } }))

describe('useCopyToClipboard', () => {
  afterEach(() => {
    vi.useRealTimers()
    vi.restoreAllMocks()
  })

  it('copies text via Clipboard API and resets copied state after delay', async () => {
    vi.useFakeTimers()
    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText },
      configurable: true,
    })

    const { result } = renderHook(() => useCopyToClipboard({ resetMs: 1000 }))

    let ok = false
    await act(async () => {
      ok = await result.current.copy('trace-123')
    })

    expect(ok).toBe(true)
    expect(writeText).toHaveBeenCalledWith('trace-123')
    expect(result.current.copied).toBe(true)
    expect(toast.success).toHaveBeenCalledWith('클립보드에 복사했습니다.')

    act(() => {
      vi.advanceTimersByTime(1000)
    })
    expect(result.current.copied).toBe(false)
  })

  it('falls back to execCommand when Clipboard API is unavailable', async () => {
    Object.defineProperty(navigator, 'clipboard', {
      value: undefined,
      configurable: true,
    })
    const execCommand = vi.fn().mockReturnValue(true)
    // eslint-disable-next-line @typescript-eslint/no-deprecated -- 구현의 HTTP 대체 경로(execCommand)를 시험한다
    document.execCommand = execCommand

    const { result } = renderHook(() => useCopyToClipboard({ successMessage: null }))

    let ok = false
    await act(async () => {
      ok = await result.current.copy('fallback-text')
    })

    expect(ok).toBe(true)
    expect(execCommand).toHaveBeenCalledWith('copy')
    expect(toast.success).not.toHaveBeenCalled()
  })
})
