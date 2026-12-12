import { api, isSessionRejected, postWithoutToken, refreshAccessToken } from '@/shared/api/client'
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

/** 일시 장애(네트워크·5xx)일 때 다시 시도하기 전 대기 시간 - 그 사이 화면은 'initializing'(로딩) */
const RESTORE_RETRY_DELAYS_MS = [1_000, 3_000]

/**
 * 앱 시작 시 refresh cookie 로 세션 복구 시도 (새로고침 대응).
 * 토큰이 거부되면 바로 로그아웃 상태, 배포 중 재시작 같은 일시 장애면 몇 번 더 시도한 뒤 포기한다.
 */
export async function restoreSession({ retryDelaysMs = RESTORE_RETRY_DELAYS_MS } = {}): Promise<void> {
  for (let attempt = 0; ; attempt++) {
    try {
      await refreshAccessToken()
      return
    } catch (e) {
      if (isSessionRejected(e) || attempt >= retryDelaysMs.length) {
        useAuthStore.getState().clear()
        return
      }
      await new Promise((resolve) => setTimeout(resolve, retryDelaysMs[attempt]))
    }
  }
}
