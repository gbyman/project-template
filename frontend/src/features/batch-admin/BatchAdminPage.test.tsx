import { screen } from '@testing-library/react'
import { http } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { renderWithProviders } from '@/test/render'
import { fail, ok, server } from '@/test/server'
import BatchAdminPage from './BatchAdminPage'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

describe('BatchAdminPage', () => {
  it('shows the load error instead of "add a ManualBatchJob bean" when the job list fails', async () => {
    server.use(
      http.get('/api/admin/batch/jobs', () => fail(500, 'C999', '서버 오류가 발생했습니다.')),
      http.get('/api/admin/batch/job-names', () => ok([])),
      http.get('/api/admin/batch/executions', () => ok({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 })),
    )
    renderWithProviders(<BatchAdminPage />)

    expect(await screen.findByRole('alert')).toHaveTextContent('서버 오류가 발생했습니다.')
    expect(screen.queryByText(/ManualBatchJob/)).not.toBeInTheDocument()
  })
})
