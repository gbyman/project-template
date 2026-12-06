import { lazy } from 'react'
import { createBrowserRouter } from 'react-router'
import { AppLayout } from '@/layouts/AppLayout'
import { ProtectedRoute } from '@/features/auth/ProtectedRoute'
import { sampleRoutes } from '@/features/sample' // @sample
import { page } from './page'

// 페이지 단위 code splitting
const LoginPage = lazy(() => import('@/features/auth/LoginPage'))
const HomePage = lazy(() => import('@/features/home/HomePage'))
const PasswordChangePage = lazy(() => import('@/features/auth/PasswordChangePage'))
const UserAdminPage = lazy(() => import('@/features/user-admin/UserAdminPage'))
const BatchAdminPage = lazy(() => import('@/features/batch-admin/BatchAdminPage'))
const AuditLogPage = lazy(() => import('@/features/audit-log/AuditLogPage'))
const NotFoundPage = lazy(() => import('./NotFoundPage'))

export const router = createBrowserRouter([
  { path: '/login', element: page(<LoginPage />) },
  {
    element: <ProtectedRoute />,
    children: [
      {
        element: <AppLayout />,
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
])
