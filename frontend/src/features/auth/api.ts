import { api, postWithoutToken, refreshAccessToken } from '@/shared/api/client'
import { useAuthStore, type AuthUser, type TokenResponse } from '@/shared/auth/authStore'

function applySession(res: TokenResponse): AuthUser {
  useAuthStore.getState().setSession(res.accessToken, res.user)
  return res.user
}

export async function login(loginId: string, password: string): Promise<AuthUser> {
  return applySession(await postWithoutToken<TokenResponse>('/api/auth/login', { loginId, password }))
}

export async function logout(): Promise<void> {
  try {
    await postWithoutToken<void>('/api/auth/logout')
  } finally {
    useAuthStore.getState().clear({ loggedOut: true })
  }
}

/** 본인 비밀번호 변경 - 성공하면 새 토큰으로 세션 갱신 (변경 강제 해제, 다른 기기 세션은 서버가 폐기) */
export async function changePassword(currentPassword: string, newPassword: string): Promise<AuthUser> {
  return applySession(await api.post<TokenResponse>('/api/auth/password', { currentPassword, newPassword }))
}

/** 앱 시작 시 refresh cookie 로 세션 복구 시도 (새로고침 대응) */
export async function restoreSession(): Promise<void> {
  try {
    await refreshAccessToken()
  } catch {
    useAuthStore.getState().clear()
  }
}
