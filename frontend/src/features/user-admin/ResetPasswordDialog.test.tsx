import { screen, waitFor } from '@testing-library/react'
import { http } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { renderWithProviders } from '@/test/render'
import { fail, ok, server } from '@/test/server'
import { ResetPasswordDialog } from './ResetPasswordDialog'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

function renderDialog() {
  const onOpenChange = vi.fn()
  const utils = renderWithProviders(<ResetPasswordDialog loginId="kim12345678" onOpenChange={onOpenChange} />)
  return { ...utils, onOpenChange }
}

describe('ResetPasswordDialog', () => {
  it('shows the server error when the password equals the target login id', async () => {
    const reason = '비밀번호는 아이디와 같을 수 없습니다.'
    let body: unknown
    server.use(
      http.post('/api/admin/users/kim12345678/reset-password', async ({ request }) => {
        body = await request.json()
        return fail(400, 'C001', '입력값이 올바르지 않습니다.', [{ field: 'password', reason }])
      }),
    )
    const { user, onOpenChange } = renderDialog()
    await user.type(screen.getByLabelText(/^새 비밀번호/), 'kim12345678')
    await user.click(screen.getByRole('button', { name: '초기화' }))

    expect(await screen.findByText(reason)).toBeInTheDocument()
    expect(body).toEqual({ password: 'kim12345678' })
    expect(onOpenChange).not.toHaveBeenCalled()
  })

  it('posts the new password and closes on success', async () => {
    let body: unknown
    server.use(
      http.post('/api/admin/users/kim12345678/reset-password', async ({ request }) => {
        body = await request.json()
        return ok(null)
      }),
    )
    const { user, onOpenChange } = renderDialog()
    await user.type(screen.getByLabelText(/^새 비밀번호/), 'Reset1234!')
    await user.click(screen.getByRole('button', { name: '초기화' }))

    await waitFor(() => expect(onOpenChange).toHaveBeenCalledWith(false))
    expect(body).toEqual({ password: 'Reset1234!' })
  })
})
