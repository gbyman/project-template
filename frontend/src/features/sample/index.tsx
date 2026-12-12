import { lazy } from 'react'
import type { RouteObject } from 'react-router'
import { Bot, LayoutDashboard, Megaphone, Rows3 } from 'lucide-react'
import { page } from '@/shared/components/page'
import type { MenuItem } from '@/shared/components/menu'

/**
 * 샘플 화면 (공지·AI 어시스턴트·대용량 그리드·샘플 대시보드).
 * router.tsx / AppLayout.tsx 는 `// @sample` 표시 줄로만 가져온다 → make remove-samples 가 이 폴더와 그 줄을 지운다.
 */
const DashboardPage = lazy(() => import('./dashboard/DashboardPage'))
const NoticeListPage = lazy(() => import('./notice/NoticeListPage'))
const AssistantPage = lazy(() => import('./assistant/AssistantPage'))
const VirtualTablePage = lazy(() => import('./examples/VirtualTablePage'))

export const sampleRoutes: RouteObject[] = [
  { path: 'sample/dashboard', element: page(<DashboardPage />) },
  { path: 'notices', element: page(<NoticeListPage />) },
  { path: 'assistant', element: page(<AssistantPage />) },
  { path: 'examples/virtual-table', element: page(<VirtualTablePage />) },
]

export const sampleMenus: MenuItem[] = [
  { to: '/sample/dashboard', label: '샘플 대시보드', icon: LayoutDashboard },
  { to: '/notices', label: '공지사항', icon: Megaphone },
  { to: '/assistant', label: 'AI 어시스턴트 (샘플)', icon: Bot },
  { to: '/examples/virtual-table', label: '대용량 그리드', icon: Rows3 },
]
