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

/** 본인 비밀번호 변경 - 성공하면 새 토큰으로 세션 갱신 (변경 강제 해제, 다른 기기 세션은 서버가 폐기) */
export async function changePassword(currentPassword: string, newPassword: string): Promise<AuthUser> {
  const res = await api.post<TokenResponse>('/api/auth/password', { currentPassword, newPassword })
  useAuthStore.getState().setSession(res.accessToken, res.user)
  return res.user
}

/** 앱 시작 시 refresh cookie 로 세션 복구 시도 (새로고침 대응) */
export async function restoreSession(): Promise<void> {
  try {
    await refreshAccessToken()
  } catch {
    useAuthStore.getState().clear()
  }
}
