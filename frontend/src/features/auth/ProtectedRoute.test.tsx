import { screen } from '@testing-library/react'
import { Route, Routes, useLocation } from 'react-router'
import { describe, expect, it } from 'vitest'
import { renderWithProviders, testAdmin, testUser } from '@/test/render'
import { useAuthStore } from '@/shared/auth/authStore'
import { ProtectedRoute } from './ProtectedRoute'

function PasswordProbe() {
  const state = useLocation().state as { from?: string } | null
  return <p>password page (from: {state?.from})</p>
}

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
        <Route path="/items" element={<p>items</p>} />
        <Route path="/password" element={<PasswordProbe />} />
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
    renderRoutes('/items')
    expect(screen.getByRole('status', { name: 'loading' })).toBeInTheDocument()
    expect(screen.queryByText('items')).not.toBeInTheDocument()
  })

  it('redirects anonymous users to login, remembering the original path including hash', () => {
    useAuthStore.getState().clear()
    renderRoutes('/items?keyword=점검#top')
    expect(screen.getByText('login page (from: /items?keyword=점검#top)')).toBeInTheDocument()
  })

  it('does not remember previous path after an explicit logout', () => {
    useAuthStore.getState().clear({ loggedOut: true })
    renderRoutes('/items?keyword=점검')
    expect(screen.getByText('login page (from: )')).toBeInTheDocument()
  })

  it('renders the page for authenticated users', () => {
    useAuthStore.getState().setSession('tok', testUser)
    renderRoutes('/items')
    expect(screen.getByText('items')).toBeInTheDocument()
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

  it('sends users who must change their password to /password, remembering the path', () => {
    useAuthStore.getState().setSession('tok', { ...testUser, passwordChangeRequired: true })
    renderRoutes('/items?keyword=a')
    expect(screen.getByText('password page (from: /items?keyword=a)')).toBeInTheDocument()
  })

  it('lets users who must change their password stay on /password', () => {
    useAuthStore.getState().setSession('tok', { ...testUser, passwordChangeRequired: true })
    renderRoutes('/password')
    expect(screen.getByText('password page (from: )')).toBeInTheDocument()
  })

  it('sends admins who must change their password to /password from admin routes too', () => {
    useAuthStore.getState().setSession('tok', { ...testAdmin, passwordChangeRequired: true })
    renderRoutes('/admin')
    expect(screen.getByText('password page (from: /admin)')).toBeInTheDocument()
  })
})
