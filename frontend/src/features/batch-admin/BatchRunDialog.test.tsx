import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http } from 'msw'
import { toast } from 'sonner'
import { describe, expect, it, vi } from 'vitest'
import { renderWithProviders } from '@/test/render'
import { fail, ok, server } from '@/test/server'
import { BatchRunDialog } from './BatchRunDialog'
import type { BatchJobInfo } from './types'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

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
    // 입력값을 선언하지 않은 배치를 이전 값으로 다시 실행 → 서버가 그 값을 거부해도 폼에는 그 칸이 없다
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
