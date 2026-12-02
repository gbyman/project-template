import { create } from 'zustand'

export interface AuthUser {
  id: number
  loginId: string
  name: string
  role: 'USER' | 'ADMIN' | string
}

type AuthStatus = 'initializing' | 'authenticated' | 'anonymous'

interface AuthState {
  /** Access token 은 메모리에만 보관 (XSS 로 localStorage 탈취 방지). 새로고침 시 refresh cookie 로 복구 */
  accessToken: string | null
  user: AuthUser | null
  status: AuthStatus
  setSession: (accessToken: string, user: AuthUser) => void
  clear: () => void
}

export const useAuthStore = create<AuthState>((set) => ({
  accessToken: null,
  user: null,
  status: 'initializing',
  setSession: (accessToken, user) => set({ accessToken, user, status: 'authenticated' }),
  clear: () => set({ accessToken: null, user: null, status: 'anonymous' }),
}))

export const isAdmin = (user: AuthUser | null) => user?.role === 'ADMIN'
