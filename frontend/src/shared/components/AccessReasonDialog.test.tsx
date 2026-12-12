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
  it('passes the reason as entered and closes on success', async () => {
    const { user, onConfirm, onOpenChange } = renderDialog()
    await user.type(screen.getByLabelText(/^다운로드 사유/), '  월간 점검  ')
    await user.click(screen.getByRole('button', { name: '다운로드' }))
    await waitFor(() => expect(onConfirm).toHaveBeenCalledWith('  월간 점검  '))
    await waitFor(() => expect(onOpenChange).toHaveBeenCalledWith(false))
  })

  it.each([
    { reason: '   ', serverMessage: '개인정보 다운로드 사유를 입력하세요.' },
    { reason: '가'.repeat(501), serverMessage: '사유는 500자 이하여야 합니다.' },
  ])('submits the reason and shows the server field error: $serverMessage', async ({ reason, serverMessage }) => {
    const onConfirm = vi.fn(async () => {
      throw new ApiError({
        status: 400,
        code: 'C001',
        message: '입력값이 올바르지 않습니다.',
        fieldErrors: [{ field: 'reason', rejectedValue: null, reason: serverMessage }],
      })
    })
    const { user, onOpenChange } = renderDialog(onConfirm)
    await user.click(screen.getByLabelText(/^다운로드 사유/))
    await user.paste(reason)
    await user.click(screen.getByRole('button', { name: '다운로드' }))
    expect(await screen.findByText(serverMessage)).toBeInTheDocument()
    expect(onConfirm).toHaveBeenCalledWith(reason)
    expect(onOpenChange).not.toHaveBeenCalledWith(false)
  })
})
