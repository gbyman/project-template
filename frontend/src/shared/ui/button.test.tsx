import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { Button } from './button'

describe('Button', () => {
  it('renders child element cleanly with asChild (single Slot child)', () => {
    render(
      <Button asChild variant="outline">
        <a href="/home">홈으로</a>
      </Button>,
    )
    const link = screen.getByRole('link', { name: '홈으로' })
    expect(link).toHaveAttribute('href', '/home')
    expect(link).toHaveAttribute('data-slot', 'button')
  })

  it('disables button and shows spinner when loading', () => {
    render(<Button loading>저장</Button>)
    const btn = screen.getByRole('button', { name: '저장' })
    expect(btn).toBeDisabled()
    expect(btn.querySelector('.animate-spin')).toBeInTheDocument()
  })
})
