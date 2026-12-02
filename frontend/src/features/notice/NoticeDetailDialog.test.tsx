import { screen } from '@testing-library/react'
import { http } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { useAuthStore, type AuthUser } from '@/features/auth/authStore'
import { renderWithProviders, testAdmin, testUser } from '@/test/render'
import { ok, server } from '@/test/server'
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
