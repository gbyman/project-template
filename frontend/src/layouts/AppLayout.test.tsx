import { screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { useAuthStore } from '@/features/auth/authStore'
import { renderWithProviders, testAdmin, testUser } from '@/test/render'
import { AppLayout } from './AppLayout'

describe('AppLayout', () => {
  it('shows the user admin menu only to admins', () => {
    useAuthStore.getState().setSession('tok', testAdmin)
    const { unmount } = renderWithProviders(<AppLayout />)
    expect(screen.getByRole('link', { name: /사용자 관리/ })).toHaveAttribute('href', '/admin/users')
    unmount()

    useAuthStore.getState().setSession('tok', testUser)
    renderWithProviders(<AppLayout />)
    expect(screen.queryByRole('link', { name: /사용자 관리/ })).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: /비밀번호 변경/ })).toHaveAttribute('href', '/password')
  })
})
