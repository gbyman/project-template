import { screen, waitFor, within } from '@testing-library/react'
import { http } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { useAuthStore, type AuthUser } from '@/shared/auth/authStore'
import { trackUnhandledRejections } from '@/test/node'
import { renderWithProviders, testAdmin, testUser } from '@/test/render'
import { fail, ok, server } from '@/test/server'
import { NoticeDetailDialog } from './NoticeDetailDialog'
import type { NoticeDetail } from './types'

/** 버튼 노출은 UX 용. 실제 권한은 백엔드가 강제한다 (NoticeAccessIntegrationTest) */
const notice = (createdBy: string): NoticeDetail => ({
  id: 7,
  title: '점검 안내',
  content: '오늘 밤 점검합니다.',
  category: 'SYSTEM',
  pinned: false,
  viewCount: 1,
  createdBy,
  createdAt: '2026-01-01T09:00:00',
  updatedBy: createdBy,
  updatedAt: '2026-01-01T09:00:00',
})

async function renderAs(user: AuthUser, createdBy: string) {
  useAuthStore.getState().setSession('tok', user)
  server.use(http.get('/api/notices/7', () => ok(notice(createdBy))))
  renderWithProviders(<NoticeDetailDialog noticeId={7} onClose={vi.fn()} onEdit={vi.fn()} />)
  await screen.findByRole('heading', { name: '점검 안내' })
}

describe('NoticeDetailDialog buttons', () => {
  it('shows edit to the author, but not delete', async () => {
    await renderAs(testUser, testUser.loginId)
    expect(screen.getByRole('button', { name: '수정' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '삭제' })).not.toBeInTheDocument()
  })

  it('hides edit and delete from other users', async () => {
    await renderAs(testUser, 'someone-else')
    expect(screen.queryByRole('button', { name: '수정' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '삭제' })).not.toBeInTheDocument()
  })

  it('shows edit and delete to admins for any notice', async () => {
    await renderAs(testAdmin, 'someone-else')
    expect(screen.getByRole('button', { name: '수정' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '삭제' })).toBeInTheDocument()
  })
})

describe('NoticeDetailDialog load failure', () => {
  it('shows the error instead of an endless skeleton', async () => {
    useAuthStore.getState().setSession('tok', testUser)
    server.use(http.get('/api/notices/7', () => fail(404, 'N001', '공지사항을 찾을 수 없습니다.')))
    renderWithProviders(<NoticeDetailDialog noticeId={7} onClose={vi.fn()} onEdit={vi.fn()} />)

    expect(await screen.findByRole('heading', { name: '공지사항을 불러오지 못했습니다' })).toBeInTheDocument()
    expect(screen.getByText(/공지사항을 찾을 수 없습니다/)).toBeInTheDocument()
  })

  it('keeps the dialog open without an unhandled rejection when delete fails', async () => {
    const unhandled = trackUnhandledRejections()
    try {
      useAuthStore.getState().setSession('tok', testAdmin)
      const onDelete = vi.fn(() => fail(500, 'C999', '서버 오류가 발생했습니다.'))
      server.use(
        http.get('/api/notices/7', () => ok(notice('someone'))),
        http.delete('/api/notices/7', onDelete),
      )
      const onClose = vi.fn()
      const { user } = renderWithProviders(<NoticeDetailDialog noticeId={7} onClose={onClose} onEdit={vi.fn()} />)
      await screen.findByRole('heading', { name: '점검 안내' })

      await user.click(screen.getByRole('button', { name: '삭제' }))
      await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: '삭제' }))
      await waitFor(() => expect(onDelete).toHaveBeenCalledOnce())
      await new Promise((resolve) => setTimeout(resolve, 20))

      expect(unhandled.reasons).toEqual([])
      expect(onClose).not.toHaveBeenCalled()
      expect(screen.getByRole('heading', { name: '점검 안내' })).toBeInTheDocument()
    } finally {
      unhandled.stop()
    }
  })

  it('keeps showing the loaded notice when a background refetch fails', async () => {
    useAuthStore.getState().setSession('tok', testUser)
    server.use(http.get('/api/notices/7', () => ok(notice('someone'))))
    const { queryClient } = renderWithProviders(<NoticeDetailDialog noticeId={7} onClose={vi.fn()} onEdit={vi.fn()} />)
    await screen.findByRole('heading', { name: '점검 안내' })

    server.use(http.get('/api/notices/7', () => fail(503, 'HTTP_503', '점검 중')))
    await queryClient.refetchQueries()
    await waitFor(() => expect(queryClient.getQueryCache().getAll().some((q) => q.state.status === 'error')).toBe(true))

    expect(screen.getByRole('heading', { name: '점검 안내' })).toBeInTheDocument()
    expect(screen.queryByText('공지사항을 불러오지 못했습니다')).not.toBeInTheDocument()
  })
})
