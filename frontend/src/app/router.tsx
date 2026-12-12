import { lazy } from 'react'
import { createBrowserRouter, Outlet, ScrollRestoration } from 'react-router'
import { AppLayout } from '@/layouts/AppLayout'
import { ProtectedRoute } from '@/features/auth/ProtectedRoute'
import { sampleRoutes } from '@/features/sample' // @sample
import { page } from '@/shared/components/page'
import { RouteErrorPage } from './RouteErrorPage'

// 페이지 단위 code splitting
const LoginPage = lazy(() => import('@/features/auth/LoginPage'))
const HomePage = lazy(() => import('@/features/home/HomePage'))
const PasswordChangePage = lazy(() => import('@/features/auth/PasswordChangePage'))
const UserAdminPage = lazy(() => import('@/features/user-admin/UserAdminPage'))
const BatchAdminPage = lazy(() => import('@/features/batch-admin/BatchAdminPage'))
const AuditLogPage = lazy(() => import('@/features/audit-log/AuditLogPage'))
const NotFoundPage = lazy(() => import('./NotFoundPage'))

/** Data Router 루트 셸: 페이지 이동 시 스크롤 최상단 초기화 및 뒤로가기 시 스크롤 위치 복원 */
function RootLayout() {
  return (
    <>
      <Outlet />
      <ScrollRestoration />
    </>
  )
}

export const router = createBrowserRouter([
  {
    element: <RootLayout />,
    errorElement: <RouteErrorPage />,
    children: [
      { path: '/login', element: page(<LoginPage />) },
      {
        element: <ProtectedRoute />,
        children: [
          {
            element: <AppLayout />,
            errorElement: <RouteErrorPage />,
            children: [
              { index: true, element: page(<HomePage />) },
              { path: 'password', element: page(<PasswordChangePage />) },
              ...sampleRoutes, // @sample
              // ADMIN 전용 라우트 (메뉴는 layouts/AppLayout 의 MENUS 에 roles: ['ADMIN'])
              {
                element: <ProtectedRoute requireAdmin />,
                children: [
                  { path: 'admin/users', element: page(<UserAdminPage />) },
                  { path: 'admin/batch', element: page(<BatchAdminPage />) },
                  { path: 'admin/audit-logs', element: page(<AuditLogPage />) },
                ],
              },
              { path: '*', element: page(<NotFoundPage />) },
            ],
          },
        ],
      },
    ],
  },
])
