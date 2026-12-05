import type { ReactNode } from 'react'
import { QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import { http } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import type { PageResponse } from '@/shared/api/types'
import { createTestQueryClient } from '@/test/render'
import { ok, server } from '@/test/server'
import { batchAdminKeys, useBatchExecutions, useRecoverExecution, useRunBatch } from './api'
import type { BatchExecutionRow } from './types'

function wrapperWith(client = createTestQueryClient()) {
  return {
    client,
    wrapper: ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>,
  }
}

const emptyPage: PageResponse<BatchExecutionRow> = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }

describe('useBatchExecutions', () => {
  it('sends toExclusive as the day after to and skips empty params', async () => {
    let query: URLSearchParams | undefined
    server.use(
      http.get('/api/admin/batch/executions', ({ request }) => {
        query = new URL(request.url).searchParams
        return ok(emptyPage)
      }),
    )
    const { wrapper } = wrapperWith()
    const { result } = renderHook(
      () => useBatchExecutions({ jobName: '', status: 'FAILED', from: '2026-12-01', to: '2026-12-31' }, { page: 0, size: 20 }),
      { wrapper },
    )

    await waitFor(() => expect(result.current.isSuccess).toBe(true))
    expect(Object.fromEntries(query!)).toEqual({
      status: 'FAILED', from: '2026-12-01', toExclusive: '2027-01-01', page: '0', size: '20',
    })
  })
})

describe('polling after a run', () => {
  it('keeps polling for a while even before the new execution appears', async () => {
    let calls = 0
    server.use(
      http.get('/api/admin/batch/executions', () => {
        calls += 1
        return ok(emptyPage)
      }),
    )
    const { wrapper } = wrapperWith()
    renderHook(() => useBatchExecutions({}, { page: 0, size: 20 }, Date.now() + 5000), { wrapper })

    await waitFor(() => expect(calls).toBeGreaterThanOrEqual(2), { timeout: 3000 })
  })
})

describe('batch mutations', () => {
  it('runs a batch with values as query params and invalidates batch queries', async () => {
    let url: URL | undefined
    server.use(
      http.post('/api/admin/batch/:name/async', ({ request }) => {
        url = new URL(request.url)
        return ok(null, { status: 202 })
      }),
    )
    const { client, wrapper } = wrapperWith()
    const invalidate = vi.spyOn(client, 'invalidateQueries')
    const { result } = renderHook(() => useRunBatch(), { wrapper })

    await act(async () => {
      await result.current.mutateAsync({ name: 'notice-archive', values: { retentionDays: ' 30 ', memo: '' } })
    })

    expect(url?.pathname).toBe('/api/admin/batch/notice-archive/async')
    expect(Object.fromEntries(url!.searchParams)).toEqual({ retentionDays: '30' })
    expect(invalidate).toHaveBeenCalledWith({ queryKey: batchAdminKeys.all })
  })

  it('recovers an execution and invalidates batch queries', async () => {
    let path: string | undefined
    server.use(
      http.post('/api/admin/batch/executions/:id/recover', ({ request }) => {
        path = new URL(request.url).pathname
        return ok(null)
      }),
    )
    const { client, wrapper } = wrapperWith()
    const invalidate = vi.spyOn(client, 'invalidateQueries')
    const { result } = renderHook(() => useRecoverExecution(), { wrapper })

    await act(async () => {
      await result.current.mutateAsync(42)
    })

    expect(path).toBe('/api/admin/batch/executions/42/recover')
    expect(invalidate).toHaveBeenCalledWith({ queryKey: batchAdminKeys.all })
  })
})
