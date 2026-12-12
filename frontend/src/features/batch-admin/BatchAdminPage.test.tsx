import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http } from 'msw'
import { toast } from 'sonner'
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

  it('tells the admin why a re-run cannot start when the batch is no longer registered', async () => {
    server.use(
      http.get('/api/admin/batch/jobs', () => ok([])),
      http.get('/api/admin/batch/job-names', () => ok(['goneJob'])),
      http.get('/api/admin/batch/executions', () =>
        ok({
          content: [
            {
              id: 9, jobName: 'goneJob', manualName: 'gone', status: 'COMPLETED', exitCode: 'COMPLETED',
              createTime: '2026-12-05T10:00:00', startTime: '2026-12-05T10:00:01', endTime: '2026-12-05T10:00:04',
              elapsedMs: 3100, requestedBy: 'admin', parameters: {},
            },
          ],
          page: 0, size: 20, totalElements: 1, totalPages: 1,
        }),
      ),
    )
    const user = userEvent.setup()
    renderWithProviders(<BatchAdminPage />)

    await user.click(await screen.findByRole('button', { name: '다시 실행' }))
    expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('다시 실행할 수 없습니다'))
  })
})
