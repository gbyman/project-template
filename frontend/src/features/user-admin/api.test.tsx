import type { ReactNode } from 'react'
import { QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import { http } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import type { PageResponse } from '@/shared/api/types'
import { createTestQueryClient } from '@/test/render'
import { ok, server } from '@/test/server'
import {
  useChangeUserRole,
  useCreateUser,
  useDisableUser,
  useEnableUser,
  useResetUserPassword,
  useUnlockUser,
  userAdminKeys,
  useUserList,
} from './api'
import type { UserRow } from './types'

function wrapperWith(client = createTestQueryClient()) {
  return {
    client,
    wrapper: ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>,
  }
}

const emptyPage: PageResponse<UserRow> = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }

describe('useUserList', () => {
  it('lists users with search params and skips empty ones', async () => {
    let query: URLSearchParams | undefined
    server.use(
      http.get('/api/admin/users', ({ request }) => {
        query = new URL(request.url).searchParams
        return ok(emptyPage)
      }),
    )
    const { wrapper } = wrapperWith()
    const { result } = renderHook(
      () => useUserList({ keyword: '', role: 'ADMIN', enabled: false }, { page: 1, size: 20 }),
      { wrapper },
    )

    await waitFor(() => expect(result.current.isSuccess).toBe(true))
    expect(Object.fromEntries(query!)).toEqual({ role: 'ADMIN', enabled: 'false', page: '1', size: '20' })
  })
})

describe('user admin mutations', () => {
  it('invalidates the list after create, reset, disable, enable and unlock', async () => {
    const calls: string[] = []
    server.use(
      http.post('/api/admin/users', () => {
        calls.push('create')
        return ok(1, { status: 201 })
      }),
      http.post('/api/admin/users/:loginId/:action', ({ params }) => {
        calls.push(`${params.action as string}:${params.loginId as string}`)
        return ok(null)
      }),
    )
    const { client, wrapper } = wrapperWith()
    const invalidate = vi.spyOn(client, 'invalidateQueries')
    const { result } = renderHook(
      () => ({
        create: useCreateUser(),
        reset: useResetUserPassword(),
        disable: useDisableUser(),
        enable: useEnableUser(),
        unlock: useUnlockUser(),
      }),
      { wrapper },
    )

    await act(async () => {
      await result.current.create.mutateAsync({ loginId: 'kim01', name: '김', role: 'USER', password: 'Welcome1234!' })
      await result.current.reset.mutateAsync({ loginId: 'kim01', password: 'Reset1234!' })
      await result.current.disable.mutateAsync('kim01')
      await result.current.enable.mutateAsync('kim01')
      await result.current.unlock.mutateAsync('kim01')
    })

    expect(calls).toEqual(['create', 'reset-password:kim01', 'disable:kim01', 'enable:kim01', 'unlock:kim01'])
    expect(invalidate).toHaveBeenCalledTimes(5)
    for (const [arg] of invalidate.mock.calls) {
      expect(arg).toEqual({ queryKey: userAdminKeys.all })
    }
  })
})

describe('useChangeUserRole', () => {
  it('sends PATCH with role and invalidates the list', async () => {
    let body: unknown
    let loginId: string | undefined
    server.use(
      http.patch('/api/admin/users/:loginId/role', async ({ request, params }) => {
        loginId = params.loginId as string
        body = await request.json()
        return ok(null)
      }),
    )
    const { client, wrapper } = wrapperWith()
    const invalidate = vi.spyOn(client, 'invalidateQueries')
    const { result } = renderHook(() => useChangeUserRole(), { wrapper })

    await act(async () => {
      await result.current.mutateAsync({ loginId: 'kim.01', role: 'ADMIN' })
    })

    expect(loginId).toBe('kim.01')
    expect(body).toEqual({ role: 'ADMIN' })
    expect(invalidate).toHaveBeenCalledWith({ queryKey: userAdminKeys.all })
  })
})
