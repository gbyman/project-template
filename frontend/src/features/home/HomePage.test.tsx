import { describe, expect, it } from 'vitest'
import { screen } from '@testing-library/react'
import { renderWithProviders, testUser } from '@/test/render'
import { useAuthStore } from '@/features/auth/authStore'
import HomePage from './HomePage'

describe('HomePage', () => {
  it('greets the logged-in user without calling any API', () => {
    useAuthStore.getState().setSession('token', testUser)

    renderWithProviders(<HomePage />)

    // API 를 부르면 MSW 미처리 요청으로 테스트가 실패한다 (test/setup.ts)
    expect(screen.getByText(/사용자님/)).toBeInTheDocument()
  })
})
