import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { renderWithProviders } from '@/test/render'
import { IdleTimeoutDialog } from './IdleTimeoutDialog'

function setup() {
  const onExtend = vi.fn()
  const onLogout = vi.fn()
  renderWithProviders(<IdleTimeoutDialog open remainingSeconds={42} onExtend={onExtend} onLogout={onLogout} />)
  return { onExtend, onLogout }
}

describe('IdleTimeoutDialog', () => {
  it('shows the remaining seconds', () => {
    setup()
    expect(screen.getByText(/42초 후/)).toBeInTheDocument()
  })

  /** Esc 는 "닫기"일 뿐 - 로그아웃시키면 안 된다 (작성 중 내용 손실) */
  it('Esc neither logs out nor extends', async () => {
    const { onExtend, onLogout } = setup()
    await userEvent.keyboard('{Escape}')
    expect(onLogout).not.toHaveBeenCalled()
    expect(onExtend).not.toHaveBeenCalled()
  })

  it('extends with the primary button and logs out with the logout button', async () => {
    const { onExtend, onLogout } = setup()
    await userEvent.click(screen.getByRole('button', { name: '세션 연장' }))
    expect(onExtend).toHaveBeenCalledOnce()
    expect(onLogout).not.toHaveBeenCalled()

    await userEvent.click(screen.getByRole('button', { name: '로그아웃' }))
    expect(onLogout).toHaveBeenCalledOnce()
  })
})
