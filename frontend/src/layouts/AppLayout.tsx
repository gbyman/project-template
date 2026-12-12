import { useEffect, useState } from 'react'
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router'
import { House, KeyRound, ListChecks, LogOut, Menu, ShieldCheck, Users, X } from 'lucide-react'
import { Button, buttonVariants } from '@/shared/ui/button'
import { Badge } from '@/shared/ui/badge'
import { ErrorBoundary } from '@/shared/components/ErrorBoundary'
import { env } from '@/shared/config/env'
import { cn } from '@/shared/lib/utils'
import { logout } from '@/features/auth/api'
import { isAdmin, useAuthStore } from '@/shared/auth/authStore'
import { sampleMenus } from '@/features/sample' // @sample
import type { MenuItem } from '@/shared/components/menu'

/** 메뉴 정의 - roles 가 있으면 그 역할에게만 표시 (화면 접근은 라우트 가드 + 백엔드가 강제, 메뉴는 UX 용) */
const MENUS: MenuItem[] = [
  { to: '/', label: '홈', icon: House, end: true },
  ...sampleMenus, // @sample
  { to: '/admin/users', label: '사용자 관리', icon: Users, roles: ['ADMIN'] },
  { to: '/admin/batch', label: '배치 관리', icon: ListChecks, roles: ['ADMIN'] },
  { to: '/admin/audit-logs', label: '감사 로그', icon: ShieldCheck, roles: ['ADMIN'] },
]

function NavItems({ menus, onSelect }: { menus: MenuItem[]; onSelect?: () => void }) {
  return (
    <nav className="flex flex-1 flex-col gap-1 px-3 py-2">
      {menus.map((m) => (
        <NavLink
          key={m.to}
          to={m.to}
          end={m.end}
          onClick={onSelect}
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
  )
}

export function AppLayout() {
  const user = useAuthStore((s) => s.user)
  const location = useLocation()
  const navigate = useNavigate()
  const menus = MENUS.filter((m) => !m.roles || (user != null && m.roles.includes(user.role)))

  const [mobileMenuOpen, setMobileMenuOpen] = useState(false)
  const [prevLocationKey, setPrevLocationKey] = useState(location.key)
  if (prevLocationKey !== location.key) {
    setPrevLocationKey(location.key)
    if (mobileMenuOpen) setMobileMenuOpen(false)
  }

  useEffect(() => {
    if (!mobileMenuOpen) return
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setMobileMenuOpen(false)
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [mobileMenuOpen])

  const onLogout = async () => {
    await logout()
    navigate('/login', { replace: true, state: null })
  }

  const canVoluntaryPasswordChange = !user?.passwordChangeRequired && location.pathname !== '/password'
  const passwordLinkState = canVoluntaryPasswordChange
    ? { from: location.pathname + location.search + location.hash, voluntary: true }
    : location.state

  return (
    <div className="flex min-h-screen bg-muted/30">
      <aside className="hidden w-60 shrink-0 flex-col bg-sidebar text-sidebar-foreground md:flex">
        <div className="flex h-14 items-center px-5 text-base font-semibold">{env.appTitle}</div>
        <NavItems menus={menus} />
      </aside>

      {mobileMenuOpen && (
        <div className="fixed inset-0 z-50 flex md:hidden" role="dialog" aria-modal="true" aria-label="메뉴">
          <div className="fixed inset-0 bg-black/40" aria-hidden="true" onClick={() => setMobileMenuOpen(false)} />
          <aside className="relative z-10 flex w-64 max-w-[80vw] flex-col bg-sidebar text-sidebar-foreground shadow-lg">
            <div className="flex h-14 items-center justify-between px-4 text-base font-semibold">
              <span className="truncate">{env.appTitle}</span>
              <Button
                variant="ghost"
                size="icon"
                aria-label="메뉴 닫기"
                className="text-sidebar-foreground hover:bg-sidebar-accent hover:text-sidebar-foreground"
                onClick={() => setMobileMenuOpen(false)}
              >
                <X className="size-4" />
              </Button>
            </div>
            <NavItems menus={menus} onSelect={() => setMobileMenuOpen(false)} />
          </aside>
        </div>
      )}

      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex h-14 items-center justify-between gap-3 border-b bg-background px-4 md:justify-end md:px-6">
          <div className="flex items-center gap-2 md:hidden">
            <Button variant="ghost" size="icon" aria-label="메뉴 열기" onClick={() => setMobileMenuOpen(true)}>
              <Menu className="size-5" />
            </Button>
            <span className="truncate text-sm font-semibold">{env.appTitle}</span>
          </div>
          <div className="flex items-center gap-2 md:gap-3">
            <span className="hidden text-sm sm:inline">
              {user?.name} <span className="text-muted-foreground">({user?.loginId})</span>
            </span>
            {isAdmin(user) && <Badge>ADMIN</Badge>}
            <Link
              to="/password"
              replace={!canVoluntaryPasswordChange}
              state={passwordLinkState}
              className={buttonVariants({ variant: 'ghost', size: 'sm' })}
            >
              <KeyRound /> 비밀번호 변경
            </Link>
            <Button variant="ghost" size="sm" onClick={onLogout}>
              <LogOut /> 로그아웃
            </Button>
          </div>
        </header>
        <main className="flex-1 p-6">
          <ErrorBoundary resetKey={location.key}>
            <Outlet />
          </ErrorBoundary>
        </main>
      </div>
    </div>
  )
}
