import { Navigate, Outlet, useLocation } from 'react-router'
import { Spinner } from '@/shared/ui/skeleton'
import { isAdmin, useAuthStore } from './authStore'

/** 로그인 필요 라우트. requireAdmin 이면 ADMIN 만 */
export function ProtectedRoute({ requireAdmin = false }: { requireAdmin?: boolean }) {
  const status = useAuthStore((s) => s.status)
  const user = useAuthStore((s) => s.user)
  const location = useLocation()

  if (status === 'initializing') {
    return (
      <div className="flex h-screen items-center justify-center">
        <Spinner className="size-8" />
      </div>
    )
  }
  if (status === 'anonymous') {
    return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />
  }
  if (requireAdmin && !isAdmin(user)) {
    return <Navigate to="/" replace />
  }
  return <Outlet />
}
