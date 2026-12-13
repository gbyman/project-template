import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { useAuthStore } from '@/shared/auth/authStore'
import { hasAnyRole, hasRole } from '@/shared/auth/permissions'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/shared/ui/tabs'
import { Tooltip, TooltipContent, TooltipProvider, TooltipTrigger } from '@/shared/ui/tooltip'
import { testAdmin, testUser } from '@/test/render'
import { Can } from './Can'
import { EmptyState } from './EmptyState'

describe('permissions & Can', () => {
  it('checks single and multiple roles accurately', () => {
    expect(hasRole(testAdmin, 'ADMIN')).toBe(true)
    expect(hasRole(testUser, 'ADMIN')).toBe(false)
    expect(hasRole(null, 'USER')).toBe(false)
    expect(hasAnyRole(testUser, ['ADMIN', 'USER'])).toBe(true)
    expect(hasAnyRole(testUser, ['ADMIN', 'MANAGER'])).toBe(false)
  })

  it('renders children only when user has one of the allowed roles', () => {
    useAuthStore.getState().setSession('tok', testUser)
    const { rerender } = render(
      <Can roles="ADMIN" fallback={<span>권한 없음</span>}>
        <button type="button">관리자 작업</button>
      </Can>,
    )
    expect(screen.getByText('권한 없음')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '관리자 작업' })).not.toBeInTheDocument()

    useAuthStore.getState().setSession('tok', testAdmin)
    rerender(
      <Can roles={['ADMIN', 'AUDITOR']} fallback={<span>권한 없음</span>}>
        <button type="button">관리자 작업</button>
      </Can>,
    )
    expect(screen.getByRole('button', { name: '관리자 작업' })).toBeInTheDocument()
  })
})

describe('UI primitives smoke checks (EmptyState, Tabs, Tooltip)', () => {
  it('renders EmptyState with description and action', () => {
    render(
      <EmptyState
        title="데이터가 없습니다"
        description="새 항목을 등록해 시작하세요."
        action={<button type="button">등록</button>}
      />,
    )
    expect(screen.getByText('데이터가 없습니다')).toBeInTheDocument()
    expect(screen.getByText('새 항목을 등록해 시작하세요.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '등록' })).toBeInTheDocument()
  })

  it('switches Tabs panels on click and renders Tooltip trigger', async () => {
    const user = userEvent.setup()
    render(
      <TooltipProvider>
        <Tabs defaultValue="basic">
          <TabsList>
            <TabsTrigger value="basic">기본</TabsTrigger>
            <TabsTrigger value="detail">상세</TabsTrigger>
          </TabsList>
          <TabsContent value="basic">기본 내용</TabsContent>
          <TabsContent value="detail">상세 내용</TabsContent>
        </Tabs>
        <Tooltip>
          <TooltipTrigger asChild>
            <button type="button">도움말</button>
          </TooltipTrigger>
          <TooltipContent>부가 설명</TooltipContent>
        </Tooltip>
      </TooltipProvider>,
    )

    expect(screen.getByText('기본 내용')).toBeInTheDocument()
    expect(screen.queryByText('상세 내용')).not.toBeInTheDocument()
    await user.click(screen.getByRole('tab', { name: '상세' }))
    expect(screen.getByText('상세 내용')).toBeInTheDocument()
    expect(screen.queryByText('기본 내용')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '도움말' })).toBeInTheDocument()
  })
})
