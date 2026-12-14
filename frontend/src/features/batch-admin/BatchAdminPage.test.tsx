import type { ReactNode } from 'react'
import { QueryClientProvider } from '@tanstack/react-query'
import { renderHook, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http } from 'msw'
import { toast } from 'sonner'
import { describe, expect, it, vi } from 'vitest'
import type { PageResponse } from '@/shared/api/types'
import { createTestQueryClient, renderWithProviders } from '@/test/render'
import { fail, ok, server } from '@/test/server'
import { useBatchExecutions } from './api'
import BatchAdminPage from './BatchAdminPage'
import { BatchExecutionDialog } from './BatchExecutionDialog'
import { BatchRunDialog } from './BatchRunDialog'
import type { BatchExecutionDetail, BatchExecutionRow, BatchJobInfo } from './types'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

const emptyPage: PageResponse<BatchExecutionRow> = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }

describe('BatchAdminPage', () => {
  it('shows the load error instead of "add a ManualBatchJob bean" when the job list fails', async () => {
    server.use(
      http.get('/api/admin/batch/jobs', () => fail(500, 'C999', '서버 오류가 발생했습니다.')),
      http.get('/api/admin/batch/job-names', () => ok([])),
      http.get('/api/admin/batch/executions', () => ok(emptyPage)),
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

  it('keeps polling executions for a while after a run even before the new execution appears', async () => {
    let calls = 0
    server.use(
      http.get('/api/admin/batch/executions', () => {
        calls += 1
        return ok(emptyPage)
      }),
    )
    const client = createTestQueryClient()
    const wrapper = ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={client}>{children}</QueryClientProvider>
    )
    renderHook(() => useBatchExecutions({}, { page: 0, size: 20 }, Date.now() + 5000), { wrapper })

    await waitFor(() => expect(calls).toBeGreaterThanOrEqual(2), { timeout: 3000 })
  })
})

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

const job: BatchJobInfo = {
  name: 'test-echo',
  label: '테스트 배치',
  description: '테스트용 배치입니다.',
  jobName: 'testEchoJob',
  running: false,
  parameters: [
    { name: 'count', label: '횟수', description: '반복할 횟수', type: 'LONG', required: false, defaultValue: '1', min: 1, max: 10 },
    { name: 'baseDate', label: '기준일', description: '', type: 'DATE', required: true, defaultValue: null, min: null, max: null },
    { name: 'memo', label: '메모', description: '', type: 'STRING', required: false, defaultValue: null, min: null, max: null },
  ],
}

function captureRun() {
  const calls: URL[] = []
  server.use(
    http.post('/api/admin/batch/:name/async', ({ request }) => {
      calls.push(new URL(request.url))
      return ok(null, { status: 202 })
    }),
  )
  return calls
}

describe('BatchRunDialog', () => {
  it('toasts a server field error for a value the form does not show', async () => {
    server.use(
      http.post('/api/admin/batch/:name/async', () =>
        fail(400, 'C001', '입력값이 올바르지 않습니다.', [{ field: 'baseDate', reason: '날짜 형식이 아닙니다.' }]),
      ),
    )
    const user = userEvent.setup()
    renderWithProviders(
      <BatchRunDialog job={{ ...job, parameters: [] }} initial={{ baseDate: '2026-13-40' }} onOpenChange={() => {}} />,
    )

    await user.click(screen.getByRole('button', { name: '실행' }))
    await waitFor(() => expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('날짜 형식이 아닙니다.')))
  })

  it('renders inputs from declared parameters', () => {
    renderWithProviders(<BatchRunDialog job={job} onOpenChange={() => {}} />)
    expect(screen.getByRole('heading', { name: '테스트 배치 실행' })).toBeInTheDocument()
    const count = screen.getByLabelText(/횟수/)
    expect(count).toHaveAttribute('type', 'number')
    expect(count).toHaveValue(1)
    expect(screen.getByText('반복할 횟수')).toBeInTheDocument()
    expect(screen.getByLabelText(/기준일/)).toHaveAttribute('type', 'date')
    expect(screen.getByLabelText(/메모/)).toHaveAttribute('type', 'text')
  })

  it('shows range and required errors before sending', async () => {
    const calls = captureRun()
    const user = userEvent.setup()
    renderWithProviders(<BatchRunDialog job={job} onOpenChange={() => {}} />)

    await user.clear(screen.getByLabelText(/횟수/))
    await user.type(screen.getByLabelText(/횟수/), '11')
    await user.click(screen.getByRole('button', { name: '실행' }))

    expect(await screen.findByText('1~10 사이여야 합니다.')).toBeInTheDocument()
    expect(screen.getByText('필수 값입니다.')).toBeInTheDocument()
    expect(calls).toHaveLength(0)
  })

  it('runs with entered values and closes', async () => {
    const calls = captureRun()
    const onOpenChange = vi.fn()
    const user = userEvent.setup()
    renderWithProviders(<BatchRunDialog job={job} onOpenChange={onOpenChange} />)

    await user.type(screen.getByLabelText(/기준일/), '2026-12-01')
    await user.click(screen.getByRole('button', { name: '실행' }))

    await waitFor(() => expect(onOpenChange).toHaveBeenCalledWith(false))
    expect(Object.fromEntries(calls[0].searchParams)).toEqual({ count: '1', baseDate: '2026-12-01' })
  })

  it('maps server field errors', async () => {
    server.use(
      http.post('/api/admin/batch/:name/async', () =>
        fail(400, 'C001', '입력값이 올바르지 않습니다.', [{ field: 'memo', reason: '서버가 거부한 메모입니다.' }]),
      ),
    )
    const user = userEvent.setup()
    renderWithProviders(<BatchRunDialog job={job} onOpenChange={() => {}} />)

    await user.type(screen.getByLabelText(/기준일/), '2026-12-01')
    await user.click(screen.getByRole('button', { name: '실행' }))

    expect(await screen.findByText('서버가 거부한 메모입니다.')).toBeInTheDocument()
  })

  it('prefills values from the execution being re-run', async () => {
    const calls = captureRun()
    const user = userEvent.setup()
    renderWithProviders(
      <BatchRunDialog
        job={job}
        initial={{ count: '5', baseDate: '2026-11-30', requestedBy: 'admin', requestedAt: '2026-12-05T10:00:00' }}
        onOpenChange={() => {}}
      />,
    )

    expect(screen.getByLabelText(/횟수/)).toHaveValue(5)
    expect(screen.getByLabelText(/기준일/)).toHaveValue('2026-11-30')
    await user.click(screen.getByRole('button', { name: '실행' }))

    await waitFor(() => expect(calls).toHaveLength(1))
    expect(Object.fromEntries(calls[0].searchParams)).toEqual({ count: '5', baseDate: '2026-11-30' })
  })

  it('re-runs a job without declared inputs with the previous values as they were', async () => {
    const calls = captureRun()
    const legacy: BatchJobInfo = { ...job, name: 'test-legacy', label: '기존 방식 배치', parameters: [] }
    const user = userEvent.setup()
    renderWithProviders(
      <BatchRunDialog
        job={legacy}
        initial={{ legacy: 'x', baseDate: '2026-11-30', requestedBy: 'admin', requestedAt: '2026-12-05T10:00:00' }}
        onOpenChange={() => {}}
      />,
    )

    expect(screen.getByText('이전 실행 값으로 실행합니다: legacy=x, baseDate=2026-11-30')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '실행' }))

    await waitFor(() => expect(calls).toHaveLength(1))
    expect(Object.fromEntries(calls[0].searchParams)).toEqual({ legacy: 'x', baseDate: '2026-11-30' })
  })

  it('runs a job without declared inputs and no previous values with nothing', async () => {
    const calls = captureRun()
    const user = userEvent.setup()
    renderWithProviders(<BatchRunDialog job={{ ...job, parameters: [] }} onOpenChange={() => {}} />)

    expect(screen.getByText('입력값 없이 실행합니다.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '실행' }))

    await waitFor(() => expect(calls).toHaveLength(1))
    expect(Object.fromEntries(calls[0].searchParams)).toEqual({})
  })
})
