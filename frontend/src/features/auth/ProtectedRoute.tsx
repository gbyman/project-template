import { Navigate, Outlet, useLocation } from 'react-router'
import { Spinner } from '@/shared/ui/skeleton'
import { isAdmin, useAuthStore } from '@/shared/auth/authStore'

const PASSWORD_PATH = '/password'

/** 로그인 필요 라우트. requireAdmin 이면 ADMIN 만. 비밀번호 변경이 필요하면 /password 외에는 /password 로 */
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
  if (user?.passwordChangeRequired && location.pathname !== PASSWORD_PATH) {
    return <Navigate to={PASSWORD_PATH} replace state={{ from: location.pathname + location.search }} />
  }
  if (requireAdmin && !isAdmin(user)) {
    return <Navigate to="/" replace />
  }
  return <Outlet />
}
