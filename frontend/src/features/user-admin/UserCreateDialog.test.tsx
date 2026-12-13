import { screen, waitFor } from '@testing-library/react'
import { http } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { renderWithProviders } from '@/test/render'
import { fail, ok, server } from '@/test/server'
import { UserCreateDialog } from './UserCreateDialog'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

function renderDialog() {
  const onOpenChange = vi.fn()
  const utils = renderWithProviders(<UserCreateDialog open onOpenChange={onOpenChange} />)
  return { ...utils, onOpenChange }
}

describe('UserCreateDialog', () => {
  it('validates login id format', async () => {
    const { user, onOpenChange } = renderDialog()
    await user.type(screen.getByLabelText(/^아이디/), 'a b')
    await user.type(screen.getByLabelText(/^이름/), '김')
    await user.type(screen.getByLabelText(/^초기 비밀번호/), 'short')
    await user.click(screen.getByRole('button', { name: '등록' }))

    expect(await screen.findByText('아이디는 영문·숫자·._- 3~50자입니다.')).toBeInTheDocument()
    expect(onOpenChange).not.toHaveBeenCalled()
  })

  it('posts a password and shows the server validation error', async () => {
    const reason = '서버 비밀번호 규칙에 맞지 않습니다.'
    let body: unknown
    server.use(
      http.post('/api/admin/users', async ({ request }) => {
        body = await request.json()
        return fail(400, 'C001', '입력값이 올바르지 않습니다.', [{ field: 'password', reason }])
      }),
    )
    const { user, onOpenChange } = renderDialog()
    await user.type(screen.getByLabelText(/^아이디/), 'kim01')
    await user.type(screen.getByLabelText(/^이름/), '김')
    await user.type(screen.getByLabelText(/^초기 비밀번호/), 'short')
    await user.click(screen.getByRole('button', { name: '등록' }))

    expect(await screen.findByText(reason)).toBeInTheDocument()
    expect(body).toMatchObject({ password: 'short' })
    expect(onOpenChange).not.toHaveBeenCalled()
  })

  it('shows a duplicate login id next to the field', async () => {
    server.use(
      http.post('/api/admin/users', () =>
        fail(409, 'U001', '이미 사용 중인 아이디입니다.', [{ field: 'loginId', reason: '이미 사용 중인 아이디입니다.' }]),
      ),
    )
    const { user, onOpenChange } = renderDialog()
    await user.type(screen.getByLabelText(/^아이디/), 'kim01')
    await user.type(screen.getByLabelText(/^이름/), '김')
    await user.type(screen.getByLabelText(/^초기 비밀번호/), 'Welcome1234!')
    await user.click(screen.getByRole('button', { name: '등록' }))

    expect(await screen.findByText('이미 사용 중인 아이디입니다.')).toBeInTheDocument()
    expect(screen.getByLabelText(/^아이디/)).toHaveAttribute('aria-invalid', 'true')
    expect(onOpenChange).not.toHaveBeenCalled()
  })

  it('posts the form and closes on success', async () => {
    let body: unknown
    server.use(
      http.post('/api/admin/users', async ({ request }) => {
        body = await request.json()
        return ok(5, { status: 201 })
      }),
    )
    const { user, onOpenChange } = renderDialog()
    await user.type(screen.getByLabelText(/^아이디/), 'kim01')
    await user.type(screen.getByLabelText(/^이름/), '김철수')
    await user.type(screen.getByLabelText(/^초기 비밀번호/), 'Welcome1234!')
    await user.click(screen.getByRole('button', { name: '등록' }))

    await waitFor(() => expect(onOpenChange).toHaveBeenCalledWith(false))
    expect(body).toEqual({ loginId: 'kim01', name: '김철수', role: 'USER', password: 'Welcome1234!' })
  })
})
