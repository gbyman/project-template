import { Link, NavLink, Outlet, useNavigate } from 'react-router'
import { House, KeyRound, ListChecks, LogOut, ShieldCheck, Users } from 'lucide-react'
import { Button, buttonVariants } from '@/shared/ui/button'
import { Badge } from '@/shared/ui/badge'
import { ErrorBoundary } from '@/shared/components/ErrorBoundary'
import { env } from '@/shared/config/env'
import { cn } from '@/shared/lib/utils'
import { logout } from '@/features/auth/api'
import { isAdmin, useAuthStore } from '@/features/auth/authStore'
import { sampleMenus } from '@/features/sample' // @sample
import type { MenuItem } from './menu'

/** 메뉴 정의 - roles 가 있으면 그 역할에게만 표시 (화면 접근은 라우트 가드 + 백엔드가 강제, 메뉴는 UX 용) */
const MENUS: MenuItem[] = [
  { to: '/', label: '홈', icon: House, end: true },
  ...sampleMenus, // @sample
  { to: '/admin/users', label: '사용자 관리', icon: Users, roles: ['ADMIN'] },
  { to: '/admin/batch', label: '배치 관리', icon: ListChecks, roles: ['ADMIN'] },
  { to: '/admin/audit-logs', label: '감사 로그', icon: ShieldCheck, roles: ['ADMIN'] },
]

export function AppLayout() {
  const user = useAuthStore((s) => s.user)
  const navigate = useNavigate()
  const menus = MENUS.filter((m) => !m.roles || (user != null && m.roles.includes(user.role)))

  const onLogout = async () => {
    await logout()
    navigate('/login', { replace: true })
  }

  return (
    <div className="flex min-h-screen bg-muted/30">
      <aside className="hidden w-60 shrink-0 flex-col bg-sidebar text-sidebar-foreground md:flex">
        <div className="flex h-14 items-center px-5 text-base font-semibold">{env.appTitle}</div>
        <nav className="flex flex-1 flex-col gap-1 px-3 py-2">
          {menus.map((m) => (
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
          {isAdmin(user) && <Badge>ADMIN</Badge>}
          <Link to="/password" className={buttonVariants({ variant: 'ghost', size: 'sm' })}>
            <KeyRound /> 비밀번호 변경
          </Link>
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
