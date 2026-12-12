import { screen } from '@testing-library/react'
import { http } from 'msw'
import { describe, expect, it } from 'vitest'
import { renderWithProviders } from '@/test/render'
import { fail, server } from '@/test/server'
import DashboardPage from './DashboardPage'

describe('DashboardPage', () => {
  it('shows the load error instead of zero counts when stats fail', async () => {
    server.use(http.get('/api/notices/stats', () => fail(500, 'C999', '서버 오류가 발생했습니다.')))
    renderWithProviders(<DashboardPage />)

    expect(await screen.findByRole('alert')).toHaveTextContent('서버 오류가 발생했습니다.')
    expect(screen.queryByText('0')).not.toBeInTheDocument()
  })
})
