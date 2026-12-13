import {
  api,
  assertCurrentSession,
  isSessionRejected,
  postWithoutToken,
  refreshAccessToken,
  waitForPendingRefresh,
} from '@/shared/api/client'
import { API } from '@/shared/api/endpoints'
import { useAuthStore, type AuthUser, type TokenResponse } from '@/shared/auth/authStore'
import { broadcastAuthEvent } from '@/shared/auth/authSync'

/**
 * 명시적 로그아웃 표시 (다음 로그인까지). 로그아웃 요청이 실패하면 서버의 refresh cookie 가 살아 있으므로,
 * 표시가 있는 동안은 새로고침해도 그 cookie 로 세션을 되살리지 않는다 (공용 PC 의 다음 사용자 보호).
 */
const LOGGED_OUT_KEY = 'auth.loggedOut'
let logoutRequest: Promise<void> | undefined

function setLoggedOutMark(on: boolean) {
  try {
    if (on) localStorage.setItem(LOGGED_OUT_KEY, '1')
    else localStorage.removeItem(LOGGED_OUT_KEY)
  } catch {
    /* 저장소를 못 쓰는 브라우저(사생활 보호 모드 등) - 표시 없이 동작 */
  }
}

function hasLoggedOutMark(): boolean {
  try {
    return localStorage.getItem(LOGGED_OUT_KEY) !== null
  } catch {
    return false
  }
}

function applySession(res: TokenResponse): AuthUser {
  useAuthStore.getState().setSession(res.accessToken, res.user)
  return res.user
}

export async function login(loginId: string, password: string): Promise<AuthUser> {
  // 늦게 온 로그아웃 응답이 새 로그인 쿠키를 지우지 않도록 먼저 완료를 기다린다.
  if (logoutRequest) await logoutRequest.catch(() => {})
  const epoch = useAuthStore.getState().sessionEpoch
  const session = await postWithoutToken<TokenResponse>(API.auth.login, { loginId, password })
  assertCurrentSession(epoch)
  setLoggedOutMark(false)
  const user = applySession(session)
  broadcastAuthEvent({ type: 'USER_CHANGED', userId: user.id })
  return user
}

/** 화면 세션은 즉시 지운다. 서버 호출 실패는 호출자에게 전파한다. */
export function logout(): Promise<void> {
  if (logoutRequest) return logoutRequest
  setLoggedOutMark(true)
  useAuthStore.getState().clear({ loggedOut: true })
  broadcastAuthEvent({ type: 'LOGOUT' })
  logoutRequest = waitForPendingRefresh()
    .then(() => postWithoutToken<void>(API.auth.logout))
    .finally(() => {
      logoutRequest = undefined
    })
  return logoutRequest
}

/** 본인 비밀번호 변경 - 성공하면 새 토큰으로 세션 갱신 (변경 강제 해제, 다른 기기 세션은 서버가 폐기) */
export async function changePassword(currentPassword: string, newPassword: string): Promise<AuthUser> {
  const epoch = useAuthStore.getState().sessionEpoch
  const session = await api.post<TokenResponse>(API.auth.password, { currentPassword, newPassword })
  assertCurrentSession(epoch)
  return applySession(session)
}

/** 일시 장애(네트워크·5xx)일 때 다시 시도하기 전 대기 시간 - 그 사이 화면은 'initializing'(로딩) */
const RESTORE_RETRY_DELAYS_MS = [1_000, 3_000]

/**
 * 앱 시작 시 refresh cookie 로 세션 복구 시도 (새로고침 대응).
 * 토큰이 거부되면 바로 로그아웃 상태, 배포 중 재시작 같은 일시 장애면 몇 번 더 시도한 뒤 포기한다.
 */
export async function restoreSession({ retryDelaysMs = RESTORE_RETRY_DELAYS_MS } = {}): Promise<void> {
  if (hasLoggedOutMark()) {
    useAuthStore.getState().clear({ loggedOut: true })
    return
  }
  // 이 탭은 로그아웃했지만 표시가 지워졌다 = 다른 탭에서 로그인했다 → 그 세션을 따라간다
  if (useAuthStore.getState().loggedOut) useAuthStore.getState().clear()
  const epoch = useAuthStore.getState().sessionEpoch
  for (let attempt = 0; useAuthStore.getState().sessionEpoch === epoch; attempt++) {
    try {
      await refreshAccessToken()
      return
    } catch (e) {
      if (useAuthStore.getState().sessionEpoch !== epoch) return
      if (isSessionRejected(e) || attempt >= retryDelaysMs.length) {
        useAuthStore.getState().clear()
        return
      }
      await new Promise((resolve) => setTimeout(resolve, retryDelaysMs[attempt]))
    }
  }
}
