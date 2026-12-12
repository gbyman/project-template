import { act, screen, waitFor, within } from '@testing-library/react'
import { Route, Routes } from 'react-router'
import { http, HttpResponse } from 'msw'
import { toast } from 'sonner'
import { describe, expect, it, vi } from 'vitest'
import { useAuthStore } from '@/shared/auth/authStore'
import { trackUnhandledRejections } from '@/test/node'
import { renderWithProviders, testAdmin, testUser } from '@/test/render'
import { server } from '@/test/server'
import { AppLayout } from './AppLayout'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

function renderWithRoutes() {
  return renderWithProviders(
    <Routes>
      <Route element={<AppLayout />}>
        <Route index element={<p>홈 화면</p>} />
        <Route path="admin/users" element={<p>사용자 관리 화면</p>} />
      </Route>
    </Routes>,
  )
}

describe('AppLayout', () => {
  it('goes to the login page even when the logout request fails', async () => {
    const unhandled = trackUnhandledRejections()
    try {
      useAuthStore.getState().setSession('tok', testUser)
      server.use(http.post('/api/auth/logout', () => HttpResponse.error()))
      const { user } = renderWithProviders(
        <Routes>
          <Route element={<AppLayout />}>
            <Route index element={<p>홈 화면</p>} />
          </Route>
          <Route path="login" element={<p>로그인 화면</p>} />
        </Routes>,
      )

      await user.click(screen.getByRole('button', { name: '로그아웃' }))
      expect(await screen.findByText('로그인 화면')).toBeInTheDocument()
      // 서버 세션이 끝나지 않았을 수 있음을 알린다 (정상 로그아웃처럼 보이지 않게)
      expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('로그아웃'))
      await new Promise((resolve) => setTimeout(resolve, 20))
      expect(unhandled.reasons).toEqual([])
    } finally {
      unhandled.stop()
    }
  })

  it('shows the admin menus only to admins', () => {
    useAuthStore.getState().setSession('tok', testAdmin)
    const { unmount } = renderWithProviders(<AppLayout />)
    expect(screen.getByRole('link', { name: /사용자 관리/ })).toHaveAttribute('href', '/admin/users')
    expect(screen.getByRole('link', { name: /배치 관리/ })).toHaveAttribute('href', '/admin/batch')
    expect(screen.getByRole('link', { name: /감사 로그/ })).toHaveAttribute('href', '/admin/audit-logs')
    unmount()

    useAuthStore.getState().setSession('tok', testUser)
    renderWithProviders(<AppLayout />)
    expect(screen.queryByRole('link', { name: /사용자 관리/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: /배치 관리/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: /감사 로그/ })).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: /비밀번호 변경/ })).toHaveAttribute('href', '/password')
  })

  // 작은 화면에서는 사이드바가 숨겨지므로(md:flex) 헤더의 메뉴 버튼이 같은 메뉴를 드로어로 연다
  it('closes the mobile drawer after navigating from it', async () => {
    useAuthStore.getState().setSession('tok', testAdmin)
    const { user } = renderWithRoutes()

    await user.click(screen.getByRole('button', { name: '메뉴 열기' }))
    await user.click(within(screen.getByRole('dialog')).getByRole('link', { name: /사용자 관리/ }))

    expect(screen.getByText('사용자 관리 화면')).toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('filters the mobile drawer by role, closes it with Escape and returns focus', async () => {
    useAuthStore.getState().setSession('tok', testUser)
    const { user } = renderWithRoutes()

    const openButton = screen.getByRole('button', { name: '메뉴 열기' })
    await user.click(openButton)
    const drawer = screen.getByRole('dialog')
    expect(within(drawer).getByRole('link', { name: /홈/ })).toHaveAttribute('href', '/')
    expect(within(drawer).queryByRole('link', { name: /사용자 관리/ })).not.toBeInTheDocument()

    await user.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(openButton).toHaveFocus()
  })
})

describe('AppLayout mobile drawer', () => {
  it('closes the drawer when the window grows to the desktop layout', async () => {
    const listeners: ((e: { matches: boolean }) => void)[] = []
    vi.stubGlobal('matchMedia', (query: string) => ({
      matches: false,
      media: query,
      addEventListener: (_: string, l: (e: { matches: boolean }) => void) => listeners.push(l),
      removeEventListener: () => {},
    }))
    try {
      useAuthStore.getState().setSession('tok', testUser)
      const { user } = renderWithProviders(<AppLayout />)
      await user.click(screen.getByRole('button', { name: '메뉴 열기' }))
      expect(screen.getByRole('dialog')).toBeInTheDocument()

      act(() => listeners.forEach((l) => l({ matches: true })))
      await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    } finally {
      vi.unstubAllGlobals()
    }
  })
})
