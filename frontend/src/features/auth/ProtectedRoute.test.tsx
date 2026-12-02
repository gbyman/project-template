import { screen } from '@testing-library/react'
import { Route, Routes, useLocation } from 'react-router'
import { describe, expect, it } from 'vitest'
import { renderWithProviders, testAdmin, testUser } from '@/test/render'
import { useAuthStore } from './authStore'
import { ProtectedRoute } from './ProtectedRoute'

function LoginProbe() {
  const state = useLocation().state as { from?: string } | null
  return <p>login page (from: {state?.from})</p>
}

function renderRoutes(route: string) {
  return renderWithProviders(
    <Routes>
      <Route path="/login" element={<LoginProbe />} />
      <Route element={<ProtectedRoute />}>
        <Route path="/" element={<p>home</p>} />
        <Route path="/notices" element={<p>notices</p>} />
      </Route>
      <Route element={<ProtectedRoute requireAdmin />}>
        <Route path="/admin" element={<p>admin area</p>} />
      </Route>
    </Routes>,
    { route },
  )
}

describe('ProtectedRoute', () => {
  it('shows a spinner while the session is being restored', () => {
    renderRoutes('/notices')
    expect(screen.getByRole('status', { name: 'loading' })).toBeInTheDocument()
    expect(screen.queryByText('notices')).not.toBeInTheDocument()
  })

  it('redirects anonymous users to login, remembering the original path', () => {
    useAuthStore.getState().clear()
    renderRoutes('/notices?keyword=점검')
    expect(screen.getByText('login page (from: /notices?keyword=점검)')).toBeInTheDocument()
  })

  it('renders the page for authenticated users', () => {
    useAuthStore.getState().setSession('tok', testUser)
    renderRoutes('/notices')
    expect(screen.getByText('notices')).toBeInTheDocument()
  })

  it('sends non-admin users home from admin routes', () => {
    useAuthStore.getState().setSession('tok', testUser)
    renderRoutes('/admin')
    expect(screen.getByText('home')).toBeInTheDocument()
  })

  it('allows admins into admin routes', () => {
    useAuthStore.getState().setSession('tok', testAdmin)
    renderRoutes('/admin')
    expect(screen.getByText('admin area')).toBeInTheDocument()
  })
})
