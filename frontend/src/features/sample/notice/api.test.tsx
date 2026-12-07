import type { ReactNode } from 'react'
import { QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import { http } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import type { PageResponse } from '@/shared/api/types'
import { createTestQueryClient } from '@/test/render'
import { ok, server } from '@/test/server'
import { noticeKeys, useCreateNotice, useNoticeDetail, useNoticeList } from './api'
import type { NoticeRow } from './types'

function wrapperWith(client = createTestQueryClient()) {
  return {
    client,
    wrapper: ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>,
  }
}

const emptyPage: PageResponse<NoticeRow> = { content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 }

describe('noticeKeys', () => {
  it('nests every key under notices for prefix invalidation', () => {
    const page = { page: 0, size: 10 }
    expect(noticeKeys.list({ keyword: 'a' }, page)).toEqual(['notices', 'list', { keyword: 'a' }, page])
    expect(noticeKeys.detail(3)).toEqual(['notices', 'detail', 3])
    expect(noticeKeys.stats()).toEqual(['notices', 'stats'])
  })
})

describe('useNoticeList', () => {
  it('drops empty search params from the query string', async () => {
    let query: URLSearchParams | undefined
    server.use(
      http.get('/api/notices', ({ request }) => {
        query = new URL(request.url).searchParams
        return ok(emptyPage)
      }),
    )

    const { wrapper } = wrapperWith()
    const { result } = renderHook(
      () => useNoticeList({ keyword: '', category: 'SYSTEM', from: undefined }, { page: 2, size: 20 }),
      { wrapper },
    )

    await waitFor(() => expect(result.current.isSuccess).toBe(true))
    expect(Object.fromEntries(query!)).toEqual({ category: 'SYSTEM', page: '2', size: '20' })
  })

  it('sends toExclusive as the day after to', async () => {
    let query: URLSearchParams | undefined
    server.use(
      http.get('/api/notices', ({ request }) => {
        query = new URL(request.url).searchParams
        return ok(emptyPage)
      }),
    )

    const { wrapper } = wrapperWith()
    const { result } = renderHook(
      () => useNoticeList({ from: '2026-12-01', to: '2026-12-31' }, { page: 0, size: 20 }),
      { wrapper },
    )

    await waitFor(() => expect(result.current.isSuccess).toBe(true))
    expect(Object.fromEntries(query!)).toEqual({ from: '2026-12-01', toExclusive: '2027-01-01', page: '0', size: '20' })
  })
})

describe('useNoticeDetail', () => {
  it('does not fetch until an id is given', () => {
    const { wrapper } = wrapperWith()
    // 등록된 핸들러가 없으므로 요청이 나가면 onUnhandledFrame: 'error' 로 실패한다
    const { result } = renderHook(() => useNoticeDetail(null), { wrapper })
    expect(result.current.fetchStatus).toBe('idle')
  })
})

describe('useCreateNotice', () => {
  it('posts the form and invalidates notice queries', async () => {
    let body: unknown
    server.use(
      http.post('/api/notices', async ({ request }) => {
        body = await request.json()
        return ok(42)
      }),
    )

    const { client, wrapper } = wrapperWith()
    const invalidate = vi.spyOn(client, 'invalidateQueries')
    const { result } = renderHook(() => useCreateNotice(), { wrapper })

    const form = { title: '제목', content: '내용', category: 'GENERAL' as const, pinned: false }
    let createdId: number | undefined
    await act(async () => {
      createdId = await result.current.mutateAsync(form)
    })

    expect(body).toEqual(form)
    expect(createdId).toBe(42)
    expect(invalidate).toHaveBeenCalledWith({ queryKey: noticeKeys.all })
  })
})
