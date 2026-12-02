import { lazy, Suspense, type ReactNode } from 'react'
import { createBrowserRouter } from 'react-router'
import { Spinner } from '@/shared/ui/skeleton'
import { AppLayout } from '@/layouts/AppLayout'
import { ProtectedRoute } from '@/features/auth/ProtectedRoute'

// 페이지 단위 code splitting
const LoginPage = lazy(() => import('@/features/auth/LoginPage'))
const DashboardPage = lazy(() => import('@/features/dashboard/DashboardPage'))
const NoticeListPage = lazy(() => import('@/features/notice/NoticeListPage'))
const AssistantPage = lazy(() => import('@/features/assistant/AssistantPage'))
const VirtualTablePage = lazy(() => import('@/features/examples/VirtualTablePage'))
const NotFoundPage = lazy(() => import('./NotFoundPage'))

const page = (node: ReactNode) => (
  <Suspense
    fallback={
      <div className="flex h-40 items-center justify-center">
        <Spinner />
      </div>
    }
  >
    {node}
  </Suspense>
)

export const router = createBrowserRouter([
  { path: '/login', element: page(<LoginPage />) },
  {
    element: <ProtectedRoute />,
    children: [
      {
        element: <AppLayout />,
        children: [
          { index: true, element: page(<DashboardPage />) },
          { path: 'notices', element: page(<NoticeListPage />) },
          { path: 'assistant', element: page(<AssistantPage />) },
          { path: 'examples/virtual-table', element: page(<VirtualTablePage />) },
          // ADMIN 전용 라우트 예시:
          // { element: <ProtectedRoute requireAdmin />, children: [{ path: 'admin/users', element: page(<UserAdminPage />) }] },
          { path: '*', element: page(<NotFoundPage />) },
        ],
      },
    ],
  },
])
