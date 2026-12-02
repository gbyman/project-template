import { api, refreshAccessToken } from '@/shared/api/client'
import { useAuthStore, type AuthUser } from './authStore'

interface TokenResponse {
  accessToken: string
  expiresIn: number
  user: AuthUser
}

export async function login(loginId: string, password: string): Promise<AuthUser> {
  const res = await api.post<TokenResponse>('/api/auth/login', { loginId, password })
  useAuthStore.getState().setSession(res.accessToken, res.user)
  return res.user
}

export async function logout(): Promise<void> {
  try {
    await api.post<void>('/api/auth/logout')
  } finally {
    useAuthStore.getState().clear()
  }
}

/** 앱 시작 시 refresh cookie 로 세션 복구 시도 (새로고침 대응) */
export async function restoreSession(): Promise<void> {
  try {
    await refreshAccessToken()
  } catch {
    useAuthStore.getState().clear()
  }
}
