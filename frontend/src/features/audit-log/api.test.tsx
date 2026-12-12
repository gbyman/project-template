import type { ReactNode } from 'react'
import { QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import { http } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import type { PageResponse } from '@/shared/api/types'
import { createTestQueryClient } from '@/test/render'
import { ok, server } from '@/test/server'
import { auditLogKeys, useAuditLogs, useVerifyAuditLogs, verifyRangeTooLong } from './api'
import type { AuditLogRow } from './types'

function wrapperWith(client = createTestQueryClient()) {
  return {
    client,
    wrapper: ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>,
  }
}

const emptyPage: PageResponse<AuditLogRow> = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }

describe('useAuditLogs', () => {
  it('sends toExclusive as the day after to and skips empty params', async () => {
    let query: URLSearchParams | undefined
    server.use(
      http.get('/api/admin/audit-logs', ({ request }) => {
        query = new URL(request.url).searchParams
        return ok(emptyPage)
      }),
    )
    const { wrapper } = wrapperWith()
    const { result } = renderHook(
      () => useAuditLogs({ from: '2026-12-01', to: '2026-12-31', actor: 'kim', action: '', target: '' }, { page: 0, size: 20 }),
      { wrapper },
    )
    await waitFor(() => expect(result.current.isSuccess).toBe(true))
    expect(Object.fromEntries(query!)).toEqual({
      from: '2026-12-01', toExclusive: '2027-01-01', actor: 'kim', page: '0', size: '20',
    })
  })
})

describe('useVerifyAuditLogs', () => {
  it('sends the period and invalidates the list', async () => {
    let query: URLSearchParams | undefined
    server.use(
      http.get('/api/admin/audit-logs/verify', ({ request }) => {
        query = new URL(request.url).searchParams
        return ok({ checked: 3, valid: true, firstBrokenId: null })
      }),
    )
    const { client, wrapper } = wrapperWith()
    const invalidate = vi.spyOn(client, 'invalidateQueries')
    const { result } = renderHook(() => useVerifyAuditLogs(), { wrapper })

    let verified: unknown
    await act(async () => {
      verified = await result.current.mutateAsync({ from: '2026-12-01', to: '2026-12-07' })
    })
    expect(verified).toEqual({ checked: 3, valid: true, firstBrokenId: null })
    expect(Object.fromEntries(query!)).toEqual({ from: '2026-12-01', toExclusive: '2026-12-08' })
    expect(invalidate).toHaveBeenCalledWith({ queryKey: auditLogKeys.all })
  })
})

describe('verifyRangeTooLong', () => {
  it('is true only over 31 days', () => {
    expect(verifyRangeTooLong('2026-01-01', '2026-01-31')).toBe(false)
    expect(verifyRangeTooLong('2026-01-01', '2026-02-01')).toBe(true)
  })
})

describe('verifyRangeTooLong with empty dates', () => {
  // 백엔드 기본값과 같게: 시작일 없음 = 7일 전(오늘 포함 7일), 종료일 없음 = 오늘
  it('uses the backend defaults instead of treating an empty date as OK', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z')) // KST 12:00
    try {
      expect(verifyRangeTooLong('2020-01-01', '')).toBe(true)
      expect(verifyRangeTooLong('', '2030-01-01')).toBe(true)
      expect(verifyRangeTooLong('', '')).toBe(false)
      expect(verifyRangeTooLong('2026-11-20', '')).toBe(false)
    } finally {
      vi.useRealTimers()
    }
  })
})
