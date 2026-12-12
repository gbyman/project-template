import type { ReactElement, ReactNode } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, type RenderOptions } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, type MemoryRouterProps } from 'react-router'
import type { AuthUser } from '@/shared/auth/authStore'

/** 테스트마다 새 QueryClient (캐시 공유 방지, 재시도 없음) */
export function createTestQueryClient() {
  return new QueryClient({
    defaultOptions: {
      queries: { retry: false, gcTime: Infinity },
      mutations: { retry: false },
    },
  })
}

/** '/path' 또는 { pathname, state } (location.state 가 필요한 화면) */
type Route = NonNullable<MemoryRouterProps['initialEntries']>[number]

interface Options extends Omit<RenderOptions, 'wrapper'> {
  route?: Route
  initialEntries?: MemoryRouterProps['initialEntries']
  initialIndex?: number
  queryClient?: QueryClient
}

/** QueryClient + Router 를 감싼 render. user-event 인스턴스를 함께 반환 */
export function renderWithProviders(
  ui: ReactElement,
  { route = '/', initialEntries, initialIndex, queryClient, ...options }: Options = {},
) {
  const client = queryClient ?? createTestQueryClient()
  const entries = initialEntries ?? [route]
  function Wrapper({ children }: { children: ReactNode }) {
    return (
      <QueryClientProvider client={client}>
        <MemoryRouter initialEntries={entries} initialIndex={initialIndex}>
          {children}
        </MemoryRouter>
      </QueryClientProvider>
    )
  }
  return { user: userEvent.setup(), queryClient: client, ...render(ui, { wrapper: Wrapper, ...options }) }
}

export const testUser: AuthUser = { id: 1, loginId: 'user', name: '사용자', role: 'USER', passwordChangeRequired: false }
export const testAdmin: AuthUser = {
  id: 2,
  loginId: 'admin',
  name: '관리자',
  role: 'ADMIN',
  passwordChangeRequired: false,
}
