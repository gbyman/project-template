import { useState } from 'react'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { today } from '@/shared/lib/date'
import { DateRangeFields } from './DateRangeFields'

function Harness({ initial = { from: '', to: '' }, showPresets = true }) {
  const [range, setRange] = useState(initial)
  return <DateRangeFields from={range.from} to={range.to} onChange={setRange} showPresets={showPresets} />
}

describe('DateRangeFields', () => {
  it('applies quick preset ranges when clicked', async () => {
    const user = userEvent.setup()
    render(<Harness />)

    await user.click(screen.getByRole('button', { name: '오늘' }))
    const todayStr = today()
    expect(screen.getByLabelText('시작일')).toHaveValue(todayStr)
    expect(screen.getByLabelText('종료일')).toHaveValue(todayStr)

    await user.click(screen.getByRole('button', { name: '7일' }))
    expect(screen.getByLabelText('종료일')).toHaveValue(todayStr)
    expect((screen.getByLabelText('시작일') as HTMLInputElement).value < todayStr).toBe(true)
  })

  it('shows validation error when from is after to', () => {
    render(<Harness initial={{ from: '2026-05-10', to: '2026-05-01' }} />)
    expect(screen.getByText('종료일은 시작일보다 같거나 뒤여야 합니다.')).toBeInTheDocument()
    expect(screen.getByLabelText('종료일')).toHaveAttribute('aria-invalid', 'true')
  })

  it('hides presets when showPresets is false', () => {
    render(<Harness showPresets={false} />)
    expect(screen.queryByRole('button', { name: '오늘' })).not.toBeInTheDocument()
  })
})
