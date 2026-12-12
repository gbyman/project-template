import { useCallback, useEffect, useState } from 'react'
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router'
import { House, KeyRound, ListChecks, LogOut, Menu, ShieldCheck, Users } from 'lucide-react'
import { Button, buttonVariants } from '@/shared/ui/button'
import { Badge } from '@/shared/ui/badge'
import { Dialog, DialogContent, DialogTitle, DialogTrigger } from '@/shared/ui/dialog'
import { Can } from '@/shared/components/Can'
import { ErrorBoundary } from '@/shared/components/ErrorBoundary'
import { IdleTimeoutDialog } from '@/shared/components/IdleTimeoutDialog'
import { env } from '@/shared/config/env'
import { useIdleTimeout } from '@/shared/hooks/useIdleTimeout'
import { cn } from '@/shared/lib/utils'
import { toast } from 'sonner'
import { logout } from '@/features/auth/api'
import { useAuthStore } from '@/shared/auth/authStore'
import { hasAnyRole } from '@/shared/auth/permissions'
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
  const menus = MENUS.filter((m) => !m.roles || hasAnyRole(user, m.roles))

  // 모바일 드로어는 화면이 바뀌면(메뉴 선택 · 뒤로가기 등) 닫는다
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false)

  // 드로어를 연 채 화면이 md 이상으로 넓어지면 닫는다 (드로어 버튼이 숨겨져 오버레이·포커스 잠금만 남는다)
  useEffect(() => {
    if (typeof window.matchMedia !== 'function') return
    const desktop = window.matchMedia('(min-width: 768px)')
    const onChange = (e: { matches: boolean }) => {
      if (e.matches) setMobileMenuOpen(false)
    }
    desktop.addEventListener('change', onChange)
    return () => desktop.removeEventListener('change', onChange)
  }, [])
  const [prevLocationKey, setPrevLocationKey] = useState(location.key)
  if (prevLocationKey !== location.key) {
    setPrevLocationKey(location.key)
    if (mobileMenuOpen) setMobileMenuOpen(false)
  }

  const onLogout = useCallback(async () => {
    try {
      await logout()
    } catch {
      // 화면 세션은 지웠고 이 브라우저는 다시 로그인할 때까지 세션을 되살리지 않는다. 서버 세션은 남았을 수 있어 알린다
      toast.error('서버에 로그아웃을 알리지 못했습니다. 공용 PC 라면 브라우저를 모두 닫아 주세요.')
    }
    navigate('/login', { replace: true, state: null })
  }, [navigate])

  const idle = useIdleTimeout({
    enabled: user != null && env.idleTimeoutMinutes > 0,
    timeoutMs: env.idleTimeoutMinutes * 60_000,
    onTimeout: () => {
      toast.info('장시간 활동이 없어 자동으로 로그아웃되었습니다.')
      void onLogout()
    },
  })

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

      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex h-14 items-center justify-between gap-3 border-b bg-background px-4 md:justify-end md:px-6">
          {/* md 미만: 같은 메뉴를 왼쪽 드로어로 (Radix Dialog - focus trap · ESC · 배경 스크롤 잠금 · 닫으면 버튼으로 포커스 복귀) */}
          <div className="flex min-w-0 items-center gap-1 md:hidden">
            <Dialog open={mobileMenuOpen} onOpenChange={setMobileMenuOpen}>
              <DialogTrigger asChild>
                <Button variant="ghost" size="icon" aria-label="메뉴 열기">
                  <Menu className="size-5" />
                </Button>
              </DialogTrigger>
              <DialogContent
                aria-describedby={undefined}
                className="top-0 left-0 flex h-full max-h-none w-64 max-w-[80vw] translate-x-0 translate-y-0 flex-col gap-0 rounded-none border-0 bg-sidebar p-0 text-sidebar-foreground sm:max-w-[80vw] [&>button]:top-5 [&>button]:text-sidebar-foreground"
              >
                <DialogTitle className="flex h-14 items-center truncate pr-12 pl-5 text-base">
                  {env.appTitle}
                </DialogTitle>
                <NavItems menus={menus} onSelect={() => setMobileMenuOpen(false)} />
              </DialogContent>
            </Dialog>
            <span className="truncate text-sm font-semibold">{env.appTitle}</span>
          </div>
          <div className="flex shrink-0 items-center gap-1 md:gap-3">
            <span className="hidden text-sm sm:inline">
              {user?.name} <span className="text-muted-foreground">({user?.loginId})</span>
            </span>
            <Can roles="ADMIN">
              <Badge>ADMIN</Badge>
            </Can>
            <Link
              to="/password"
              replace={!canVoluntaryPasswordChange}
              state={passwordLinkState}
              aria-label="비밀번호 변경"
              className={buttonVariants({ variant: 'ghost', size: 'sm' })}
            >
              <KeyRound /> <span className="hidden sm:inline">비밀번호 변경</span>
            </Link>
            <Button variant="ghost" size="sm" aria-label="로그아웃" onClick={onLogout}>
              <LogOut /> <span className="hidden sm:inline">로그아웃</span>
            </Button>
          </div>
        </header>
        <main className="flex-1 p-4 md:p-6">
          <ErrorBoundary resetKey={location.key}>
            <Outlet />
          </ErrorBoundary>
        </main>
      </div>
      <IdleTimeoutDialog
        open={idle.warningOpen}
        remainingSeconds={idle.remainingSeconds}
        onExtend={idle.extend}
        onLogout={() => void onLogout()}
      />
    </div>
  )
}
