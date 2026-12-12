import { screen } from '@testing-library/react'
import { Link, Route, Routes, useLocation, useNavigate } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { renderWithProviders } from '@/test/render'
import { ErrorBoundary } from './ErrorBoundary'

function BrokenPage(): never {
  throw new Error('boom')
}

function Harness() {
  const location = useLocation()
  const navigate = useNavigate()
  return (
    <div>
      <nav>
        <Link to="/">홈</Link>
        <Link to="/broken">오류 화면</Link>
        <button type="button" onClick={() => navigate(-1)}>
          뒤로
        </button>
      </nav>
      <ErrorBoundary resetKey={location.key}>
        <Routes>
          <Route path="/" element={<p>home ok</p>} />
          <Route path="/broken" element={<BrokenPage />} />
        </Routes>
      </ErrorBoundary>
    </div>
  )
}

describe('ErrorBoundary', () => {
  afterEach(() => vi.restoreAllMocks())

  it('resets error state when navigating back to a healthy route', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
    const { user } = renderWithProviders(<Harness />, { route: '/' })
    expect(screen.getByText('home ok')).toBeInTheDocument()

    await user.click(screen.getByRole('link', { name: '오류 화면' }))
    expect(screen.getByText('화면을 표시하는 중 문제가 발생했습니다.')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '뒤로' }))
    expect(screen.getByText('home ok')).toBeInTheDocument()
  })
})
