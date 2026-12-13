import { create } from 'zustand'

export interface AuthUser {
  id: number
  loginId: string
  name: string
  /** 'USER' | 'ADMIN' (백엔드 UserRole) */
  role: string
  /** 관리자가 등록·초기화한 비밀번호 → /password 에서 바꾸기 전에는 다른 화면·API 사용 불가 (백엔드 A103) */
  passwordChangeRequired: boolean
}

/** 로그인·refresh·비밀번호 변경 응답 (백엔드 AuthDtos.TokenResponse) */
export interface TokenResponse {
  accessToken: string
  expiresIn: number
  user: AuthUser
}

type AuthStatus = 'initializing' | 'authenticated' | 'anonymous'

interface AuthState {
  /** Access token 은 메모리에만 보관 (XSS 로 localStorage 탈취 방지). 새로고침 시 refresh cookie 로 복구 */
  accessToken: string | null
  user: AuthUser | null
  status: AuthStatus
  /** 명시적 로그아웃 직후 여부 — 로그아웃 후 뒤로가기 시 이전 사용자 경로가 state.from 에 남지 않게 한다 */
  loggedOut: boolean
  /** 로그인·로그아웃 등으로 세션이 바뀌면 증가한다. 같은 사용자의 토큰 갱신(refresh)만 유지한다. */
  sessionEpoch: number
  setSession: (accessToken: string, user: AuthUser, options?: { refresh?: boolean }) => void
  clear: (options?: { loggedOut?: boolean }) => void
  /** 서버가 A103(비밀번호 변경 필요)을 주면 표시 → ProtectedRoute 가 /password 로 보낸다 */
  requirePasswordChange: () => void
}

export const useAuthStore = create<AuthState>((set) => ({
  accessToken: null,
  user: null,
  status: 'initializing',
  loggedOut: false,
  sessionEpoch: 0,
  setSession: (accessToken, user, options) =>
    set((s) => ({
      accessToken,
      user,
      status: 'authenticated',
      loggedOut: false,
      // refresh 로 다른 사용자가 오면(다른 탭의 다른 계정 로그인) 이전 사용자로 시작한 요청을 무효로 한다
      sessionEpoch: options?.refresh && s.user?.id === user.id ? s.sessionEpoch : s.sessionEpoch + 1,
    })),
  clear: (options) =>
    set((s) => ({
      accessToken: null,
      user: null,
      status: 'anonymous',
      loggedOut: options?.loggedOut ?? false,
      sessionEpoch: s.sessionEpoch + 1,
    })),
  requirePasswordChange: () => set((s) => (s.user ? { user: { ...s.user, passwordChangeRequired: true } } : {})),
}))

export const isAdmin = (user: AuthUser | null) => user?.role === 'ADMIN'
