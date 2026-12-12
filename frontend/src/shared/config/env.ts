/**
 * 런타임 환경변수.
 * - 우선순위: window.__ENV__ (컨테이너 기동 시 env.js 생성) > import.meta.env (빌드 시점) > 기본값
 * - 이미지를 환경별로 다시 빌드하지 않기 위해 VITE_* 빌드 변수보다 런타임 값을 우선한다.
 */
interface RuntimeEnv {
  APP_TITLE?: string
  /** 비우면 same-origin(/api). 백엔드가 다른 도메인일 때만 지정 */
  API_BASE_URL?: string
  /** 무활동 자동 로그아웃 시간(분). 0 이면 비활성화, 기본 30분 */
  IDLE_TIMEOUT_MINUTES?: string
}

declare global {
  interface Window {
    __ENV__?: RuntimeEnv
  }
}

const runtime: RuntimeEnv = (typeof window !== 'undefined' && window.__ENV__) || {}

function parseIdleTimeoutMinutes(raw: string | undefined): number {
  if (raw === undefined || raw === '') return 30
  const parsed = Number(raw)
  return Number.isFinite(parsed) && parsed >= 0 ? parsed : 30
}

export const env = {
  appTitle: runtime.APP_TITLE || import.meta.env.VITE_APP_TITLE || 'Project Template',
  apiBaseUrl: runtime.API_BASE_URL ?? import.meta.env.VITE_API_BASE_URL ?? '',
  idleTimeoutMinutes: parseIdleTimeoutMinutes(
    runtime.IDLE_TIMEOUT_MINUTES ?? import.meta.env.VITE_IDLE_TIMEOUT_MINUTES,
  ),
  isDev: import.meta.env.DEV,
} as const
