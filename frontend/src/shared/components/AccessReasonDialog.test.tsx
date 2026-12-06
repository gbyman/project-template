import { screen, waitFor } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/types'
import { renderWithProviders } from '@/test/render'
import { AccessReasonDialog } from './AccessReasonDialog'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

function renderDialog(onConfirm = vi.fn(async () => {})) {
  const onOpenChange = vi.fn()
  const utils = renderWithProviders(
    <AccessReasonDialog open title="사용자 목록 다운로드" onOpenChange={onOpenChange} onConfirm={onConfirm} />,
  )
  return { ...utils, onOpenChange, onConfirm }
}

describe('AccessReasonDialog', () => {
  it('requires a reason', async () => {
    const { user, onConfirm } = renderDialog()
    await user.type(screen.getByLabelText(/^다운로드 사유/), '   ')
    await user.click(screen.getByRole('button', { name: '다운로드' }))
    expect(await screen.findByText('개인정보 다운로드 사유를 입력하세요.')).toBeInTheDocument()
    expect(onConfirm).not.toHaveBeenCalled()
  })

  it('rejects over 500 chars', async () => {
    const { user, onConfirm } = renderDialog()
    const input = screen.getByLabelText(/^다운로드 사유/)
    await user.click(input)
    await user.paste('가'.repeat(501))
    await user.click(screen.getByRole('button', { name: '다운로드' }))
    expect(await screen.findByText('사유는 500자 이하여야 합니다.')).toBeInTheDocument()
    expect(onConfirm).not.toHaveBeenCalled()
  })

  it('passes the trimmed reason and closes', async () => {
    const { user, onConfirm, onOpenChange } = renderDialog()
    await user.type(screen.getByLabelText(/^다운로드 사유/), '  월간 점검  ')
    await user.click(screen.getByRole('button', { name: '다운로드' }))
    await waitFor(() => expect(onConfirm).toHaveBeenCalledWith('월간 점검'))
    await waitFor(() => expect(onOpenChange).toHaveBeenCalledWith(false))
  })

  it('shows the server field error and stays open', async () => {
    const onConfirm = vi.fn(async () => {
      throw new ApiError({
        status: 400,
        code: 'C001',
        message: '입력값이 올바르지 않습니다.',
        fieldErrors: [{ field: 'reason', rejectedValue: null, reason: '서버가 거부한 사유' }],
      })
    })
    const { user, onOpenChange } = renderDialog(onConfirm)
    await user.type(screen.getByLabelText(/^다운로드 사유/), '점검')
    await user.click(screen.getByRole('button', { name: '다운로드' }))
    expect(await screen.findByText('서버가 거부한 사유')).toBeInTheDocument()
    expect(onOpenChange).not.toHaveBeenCalledWith(false)
  })
})
