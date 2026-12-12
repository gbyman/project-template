import { screen } from '@testing-library/react'
import { http } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { useAuthStore } from '@/shared/auth/authStore'
import { renderWithProviders, testUser } from '@/test/render'
import { ok, server } from '@/test/server'
import NoticeListPage from './NoticeListPage'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

describe('NoticeListPage', () => {
  it('labels the created-date range inputs', async () => {
    useAuthStore.getState().setSession('tok', testUser)
    server.use(http.get('/api/notices', () => ok({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 })))
    renderWithProviders(<NoticeListPage />)

    expect(await screen.findByLabelText('작성일 시작')).toHaveAttribute('type', 'date')
    expect(screen.getByLabelText('작성일 종료')).toHaveAttribute('type', 'date')
  })
})
