import { Link, NavLink, Outlet, useNavigate } from 'react-router'
import { House, KeyRound, LogOut } from 'lucide-react'
import { Button } from '@/shared/ui/button'
import { Badge } from '@/shared/ui/badge'
import { ErrorBoundary } from '@/shared/components/ErrorBoundary'
import { env } from '@/shared/config/env'
import { cn } from '@/shared/lib/utils'
import { logout } from '@/features/auth/api'
import { useAuthStore } from '@/features/auth/authStore'
import { sampleMenus } from '@/features/sample' // @sample
import type { MenuItem } from './menu'

/** 메뉴 정의 - 권한별 메뉴가 필요하면 MenuItem 에 roles 필드를 추가해 필터링 */
const MENUS: MenuItem[] = [
  { to: '/', label: '홈', icon: House, end: true },
  ...sampleMenus, // @sample
]

export function AppLayout() {
  const user = useAuthStore((s) => s.user)
  const navigate = useNavigate()

  const onLogout = async () => {
    await logout()
    navigate('/login', { replace: true })
  }

  return (
    <div className="flex min-h-screen bg-muted/30">
      <aside className="hidden w-60 shrink-0 flex-col bg-sidebar text-sidebar-foreground md:flex">
        <div className="flex h-14 items-center px-5 text-base font-semibold">{env.appTitle}</div>
        <nav className="flex flex-1 flex-col gap-1 px-3 py-2">
          {MENUS.map((m) => (
            <NavLink
              key={m.to}
              to={m.to}
              end={m.end}
              className={({ isActive }) =>
                cn(
                  'flex items-center gap-2.5 rounded-md px-3 py-2 text-sm transition-colors hover:bg-sidebar-accent',
                  isActive && 'bg-sidebar-accent font-medium',
                )
              }
            >
              <m.icon className="size-4" />
              {m.label}
            </NavLink>
          ))}
        </nav>
      </aside>

      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex h-14 items-center justify-end gap-3 border-b bg-background px-6">
          <span className="text-sm">
            {user?.name} <span className="text-muted-foreground">({user?.loginId})</span>
          </span>
          {user?.role === 'ADMIN' && <Badge>ADMIN</Badge>}
          <Button variant="ghost" size="sm" asChild>
            <Link to="/password">
              <KeyRound /> 비밀번호 변경
            </Link>
          </Button>
          <Button variant="ghost" size="sm" onClick={onLogout}>
            <LogOut /> 로그아웃
          </Button>
        </header>
        <main className="flex-1 p-6">
          <ErrorBoundary>
            <Outlet />
          </ErrorBoundary>
        </main>
      </div>
    </div>
  )
}
