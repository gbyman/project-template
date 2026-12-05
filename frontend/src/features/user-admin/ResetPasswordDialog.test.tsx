import { screen, waitFor } from '@testing-library/react'
import { http } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { renderWithProviders } from '@/test/render'
import { ok, server } from '@/test/server'
import { PASSWORD_SAME_AS_LOGIN_ID_MESSAGE } from '@/shared/lib/password'
import { ResetPasswordDialog } from './ResetPasswordDialog'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

function renderDialog() {
  const onOpenChange = vi.fn()
  const utils = renderWithProviders(<ResetPasswordDialog loginId="kim12345678" onOpenChange={onOpenChange} />)
  return { ...utils, onOpenChange }
}

describe('ResetPasswordDialog', () => {
  it('rejects a password equal to the target login id', async () => {
    const { user, onOpenChange } = renderDialog()
    await user.type(screen.getByLabelText(/^새 비밀번호/), 'kim12345678')
    await user.click(screen.getByRole('button', { name: '초기화' }))

    expect(await screen.findByText(PASSWORD_SAME_AS_LOGIN_ID_MESSAGE)).toBeInTheDocument()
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
