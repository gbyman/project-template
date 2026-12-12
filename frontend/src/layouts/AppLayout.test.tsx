import { screen, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { useAuthStore } from '@/shared/auth/authStore'
import { renderWithProviders, testAdmin, testUser } from '@/test/render'
import { AppLayout } from './AppLayout'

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

  it('opens and closes the mobile navigation drawer', async () => {
    useAuthStore.getState().setSession('tok', testAdmin)
    const { user } = renderWithProviders(<AppLayout />)

    await user.click(screen.getByRole('button', { name: '메뉴 열기' }))
    const drawer = screen.getByRole('dialog', { name: '메뉴' })
    expect(within(drawer).getByRole('link', { name: /사용자 관리/ })).toHaveAttribute('href', '/admin/users')

    await user.keyboard('{Escape}')
    expect(screen.queryByRole('dialog', { name: '메뉴' })).not.toBeInTheDocument()
  })
})
