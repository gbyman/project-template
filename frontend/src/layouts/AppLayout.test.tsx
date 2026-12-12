import { screen, within } from '@testing-library/react'
import { Route, Routes } from 'react-router'
import { describe, expect, it } from 'vitest'
import { useAuthStore } from '@/shared/auth/authStore'
import { renderWithProviders, testAdmin, testUser } from '@/test/render'
import { AppLayout } from './AppLayout'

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
