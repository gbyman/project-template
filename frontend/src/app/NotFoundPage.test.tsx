import { screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { renderWithProviders } from '@/test/render'
import NotFoundPage from './NotFoundPage'

describe('NotFoundPage', () => {
  it('renders 404 message with back button and home link without Slot crash', () => {
    renderWithProviders(<NotFoundPage />)
    expect(screen.getByText('404')).toBeInTheDocument()
    expect(screen.getByText('요청하신 페이지를 찾을 수 없습니다.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '이전 페이지' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '홈으로' })).toHaveAttribute('href', '/')
  })
})
