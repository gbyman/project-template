/**
 * 멀티 탭 인증 동기화 (BroadcastChannel 기본 + localStorage storage 이벤트 폴백).
 * 한 탭에서 로그아웃하거나 다른 계정으로 로그인하면 열려 있는 다른 탭에도 즉시 전파한다.
 */
const AUTH_SYNC_CHANNEL = 'app.auth.sync'
const AUTH_SYNC_STORAGE_KEY = 'app.auth.sync.event'

export type AuthSyncEvent =
  | { type: 'LOGOUT'; at: number }
  | { type: 'USER_CHANGED'; userId: number; at: number }

export type AuthSyncInput =
  | { type: 'LOGOUT' }
  | { type: 'USER_CHANGED'; userId: number }

export interface AuthSyncHandlers {
  onLogout: () => void
  onUserChanged?: (userId: number) => void
}

function parseEvent(raw: unknown): AuthSyncEvent | null {
  if (!raw || typeof raw !== 'object') return null
  const data = raw as Record<string, unknown>
  if (data.type === 'LOGOUT' && typeof data.at === 'number') {
    return { type: 'LOGOUT', at: data.at }
  }
  if (data.type === 'USER_CHANGED' && typeof data.userId === 'number' && typeof data.at === 'number') {
    return { type: 'USER_CHANGED', userId: data.userId, at: data.at }
  }
  return null
}

/** 다른 탭으로 인증 상태 변경 알림을 전파한다 */
export function broadcastAuthEvent(event: AuthSyncInput): void {
  const payload: AuthSyncEvent = { ...event, at: Date.now() }

  if (typeof BroadcastChannel !== 'undefined') {
    try {
      const channel = new BroadcastChannel(AUTH_SYNC_CHANNEL)
      channel.postMessage(payload)
      channel.close()
      return
    } catch {
      /* BroadcastChannel 실패 시 storage 폴백으로 진행 */
    }
  }

  try {
    localStorage.setItem(AUTH_SYNC_STORAGE_KEY, JSON.stringify(payload))
    localStorage.removeItem(AUTH_SYNC_STORAGE_KEY)
  } catch {
    /* 저장소 접근 불가 환경(사생활 보호 모드 등)에서는 무시 */
  }
}

/** 다른 탭에서 전파된 인증 이벤트를 구독한다. 반환된 함수로 정리한다. */
export function subscribeAuthSync(handlers: AuthSyncHandlers): () => void {
  const dispatch = (raw: unknown) => {
    const event = parseEvent(raw)
    if (!event) return
    if (event.type === 'LOGOUT') {
      handlers.onLogout()
    } else if (event.type === 'USER_CHANGED') {
      handlers.onUserChanged?.(event.userId)
    }
  }

  const cleanups: Array<() => void> = []

  if (typeof BroadcastChannel !== 'undefined') {
    try {
      const channel = new BroadcastChannel(AUTH_SYNC_CHANNEL)
      const onMessage = (e: MessageEvent) => dispatch(e.data)
      channel.addEventListener('message', onMessage)
      cleanups.push(() => {
        channel.removeEventListener('message', onMessage)
        channel.close()
      })
    } catch {
      /* 폴백으로 storage 리스너만 사용 */
    }
  }

  const onStorage = (e: StorageEvent) => {
    if (e.key !== AUTH_SYNC_STORAGE_KEY || !e.newValue) return
    try {
      dispatch(JSON.parse(e.newValue))
    } catch {
      /* 손상된 JSON 무시 */
    }
  }
  window.addEventListener('storage', onStorage)
  cleanups.push(() => window.removeEventListener('storage', onStorage))

  return () => {
    for (const cleanup of cleanups) {
      cleanup()
    }
  }
}
