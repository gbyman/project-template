/**
 * 멀티 탭 인증 동기화 (localStorage storage 이벤트 - 모든 브라우저 지원).
 * 한 탭에서 로그아웃하거나 다른 계정으로 로그인하면 열려 있는 다른 탭에도 즉시 전파한다.
 * storage 이벤트는 값을 바꾼 탭 자신에게는 오지 않는다.
 */
const AUTH_SYNC_STORAGE_KEY = 'app.auth.sync.event'

export type AuthSyncEvent = { type: 'LOGOUT' } | { type: 'USER_CHANGED'; userId: number }

export interface AuthSyncHandlers {
  onLogout: () => void
  onUserChanged?: (userId: number) => void
}

function parseEvent(raw: string): AuthSyncEvent | null {
  try {
    const data: unknown = JSON.parse(raw)
    if (!data || typeof data !== 'object') return null
    const event = data as Record<string, unknown>
    if (event.type === 'LOGOUT') return { type: 'LOGOUT' }
    if (event.type === 'USER_CHANGED' && typeof event.userId === 'number') {
      return { type: 'USER_CHANGED', userId: event.userId }
    }
  } catch {
    /* 손상된 JSON 무시 */
  }
  return null
}

/** 다른 탭으로 인증 상태 변경 알림을 전파한다 (쓰고 바로 지운다 - 같은 알림을 다시 보내도 이벤트가 난다) */
export function broadcastAuthEvent(event: AuthSyncEvent): void {
  try {
    localStorage.setItem(AUTH_SYNC_STORAGE_KEY, JSON.stringify(event))
    localStorage.removeItem(AUTH_SYNC_STORAGE_KEY)
  } catch {
    /* 저장소 접근 불가 환경(사생활 보호 모드 등)에서는 무시 */
  }
}

/** 다른 탭에서 전파된 인증 이벤트를 구독한다. 반환된 함수로 정리한다. */
export function subscribeAuthSync(handlers: AuthSyncHandlers): () => void {
  const onStorage = (e: StorageEvent) => {
    if (e.key !== AUTH_SYNC_STORAGE_KEY || !e.newValue) return
    const event = parseEvent(e.newValue)
    if (event?.type === 'LOGOUT') handlers.onLogout()
    else if (event?.type === 'USER_CHANGED') handlers.onUserChanged?.(event.userId)
  }
  window.addEventListener('storage', onStorage)
  return () => window.removeEventListener('storage', onStorage)
}
