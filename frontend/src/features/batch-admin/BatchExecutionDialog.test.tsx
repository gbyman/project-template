import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { renderWithProviders } from '@/test/render'
import { fail, ok, server } from '@/test/server'
import { BatchExecutionDialog } from './BatchExecutionDialog'
import type { BatchExecutionDetail, BatchExecutionRow } from './types'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

function detail(execution: Partial<BatchExecutionRow>, extra: Partial<BatchExecutionDetail> = {}): BatchExecutionDetail {
  return {
    execution: {
      id: 42,
      jobName: 'noticeArchiveJob',
      manualName: 'notice-archive',
      status: 'COMPLETED',
      exitCode: 'COMPLETED',
      createTime: '2026-12-05T10:00:00',
      startTime: '2026-12-05T10:00:01',
      endTime: '2026-12-05T10:00:04',
      elapsedMs: 3100,
      requestedBy: 'admin',
      parameters: { retentionDays: '365' },
      ...execution,
    },
    exitMessage: '',
    lastUpdated: '2026-12-05T10:00:04',
    steps: [
      {
        name: 'noticeArchiveStep', status: 'COMPLETED', readCount: 120, writeCount: 118, filterCount: 2, skipCount: 0,
        commitCount: 2, rollbackCount: 0, startTime: '2026-12-05T10:00:01', endTime: '2026-12-05T10:00:04', exitMessage: '',
      },
    ],
    ...extra,
  }
}

function serveDetail(d: BatchExecutionDetail) {
  server.use(http.get('/api/admin/batch/executions/:id', () => ok(d)))
}

describe('BatchExecutionDialog', () => {
  it('omits "N분 전" when the execution has no last-updated time', async () => {
    serveDetail(detail({ status: 'STARTED', endTime: null, elapsedMs: null, exitCode: 'UNKNOWN' }, { lastUpdated: null }))
    renderWithProviders(<BatchExecutionDialog executionId={42} onOpenChange={() => {}} />)

    expect(await screen.findByRole('button', { name: '멈춘 실행 정리' })).toBeInTheDocument()
    expect(screen.queryByText(/분 전/)).not.toBeInTheDocument()
  })

  it('shows the load error instead of an endless skeleton', async () => {
    server.use(http.get('/api/admin/batch/executions/:id', () => fail(500, 'C999', '서버 오류가 발생했습니다.')))
    renderWithProviders(<BatchExecutionDialog executionId={42} onOpenChange={() => {}} />)

    expect(await screen.findByRole('alert')).toHaveTextContent('서버 오류가 발생했습니다.')
  })

  it('shows step counts and failure message', async () => {
    serveDetail(detail({ status: 'FAILED', exitCode: 'FAILED' }, { exitMessage: 'java.lang.IllegalStateException: 실패 원인' }))
    renderWithProviders(<BatchExecutionDialog executionId={42} onOpenChange={() => {}} />)

    expect(await screen.findByText('noticeArchiveStep')).toBeInTheDocument()
    expect(screen.getByText('120')).toBeInTheDocument()
    expect(screen.getByText('118')).toBeInTheDocument()
    expect(screen.getByText('retentionDays=365')).toBeInTheDocument()
    expect(screen.getByText(/실패 원인/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '멈춘 실행 정리' })).not.toBeInTheDocument()
  })

  it('offers re-run for registered batches', async () => {
    serveDetail(detail({}))
    const onRerun = vi.fn()
    const user = userEvent.setup()
    renderWithProviders(<BatchExecutionDialog executionId={42} onOpenChange={() => {}} onRerun={onRerun} />)

    await user.click(await screen.findByRole('button', { name: '같은 값으로 다시 실행' }))
    expect(onRerun).toHaveBeenCalledWith(expect.objectContaining({ id: 42, manualName: 'notice-archive' }))
  })

  it('offers recover only for running executions and confirms first', async () => {
    serveDetail(detail({ status: 'STARTED', endTime: null, elapsedMs: null, exitCode: 'UNKNOWN' }))
    let recovered: string | undefined
    server.use(
      http.post('/api/admin/batch/executions/:id/recover', ({ params }) => {
        recovered = params.id as string
        return ok(null)
      }),
    )
    const user = userEvent.setup()
    renderWithProviders(<BatchExecutionDialog executionId={42} onOpenChange={() => {}} />)

    expect(await screen.findByText(/마지막 갱신/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '멈춘 실행 정리' }))
    const confirm = await screen.findByRole('alertdialog')
    expect(
      within(confirm).getByText('서버가 멈춰 끝나지 못한 실행만 정리하세요. 실제로 실행 중이면 같은 배치가 겹쳐 실행될 수 있습니다.'),
    ).toBeInTheDocument()
    expect(recovered).toBeUndefined()
    await user.click(within(confirm).getByRole('button', { name: '정리' }))

    await waitFor(() => expect(recovered).toBe('42'))
  })
})
