import { afterEach, describe, expect, it, vi } from 'vitest'
import { broadcastAuthEvent, subscribeAuthSync } from './authSync'

const KEY = 'app.auth.sync.event'

/** 다른 탭에서 localStorage 를 바꾼 것처럼 storage 이벤트를 보낸다 (같은 탭에는 브라우저가 보내지 않음) */
function fromOtherTab(newValue: string | null, key = KEY) {
  window.dispatchEvent(new StorageEvent('storage', { key, newValue }))
}

describe('authSync', () => {
  afterEach(() => {
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
  })

  /** 모든 브라우저가 지원하는 storage 이벤트만 쓴다 (BroadcastChannel 은 쓰지 않음) */
  it('broadcasts through localStorage only', () => {
    const channel = vi.fn()
    vi.stubGlobal('BroadcastChannel', channel)
    const writes: string[] = []
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation((key, value) => {
      if (key === KEY) writes.push(value)
    })

    const unsubscribe = subscribeAuthSync({ onLogout: vi.fn() })
    broadcastAuthEvent({ type: 'USER_CHANGED', userId: 7 })
    unsubscribe()

    expect(channel).not.toHaveBeenCalled()
    expect(writes.map((w) => JSON.parse(w))).toEqual([expect.objectContaining({ type: 'USER_CHANGED', userId: 7 })])
  })

  it('delivers LOGOUT and USER_CHANGED from other tabs until unsubscribed', () => {
    const onLogout = vi.fn()
    const onUserChanged = vi.fn()
    const unsubscribe = subscribeAuthSync({ onLogout, onUserChanged })

    fromOtherTab(JSON.stringify({ type: 'LOGOUT', id: 'a' }))
    fromOtherTab(JSON.stringify({ type: 'USER_CHANGED', userId: 99, id: 'b' }))
    expect(onLogout).toHaveBeenCalledOnce()
    expect(onUserChanged).toHaveBeenCalledWith(99)

    unsubscribe()
    fromOtherTab(JSON.stringify({ type: 'LOGOUT', id: 'c' }))
    expect(onLogout).toHaveBeenCalledOnce()
  })

  it('ignores removals, malformed payloads and other keys', () => {
    const onLogout = vi.fn()
    const onUserChanged = vi.fn()
    const unsubscribe = subscribeAuthSync({ onLogout, onUserChanged })

    fromOtherTab(null)
    fromOtherTab('{invalid-json')
    fromOtherTab(JSON.stringify({ type: 'USER_CHANGED', userId: 'x' }))
    fromOtherTab(JSON.stringify({ type: 'LOGOUT' }), 'other.key')

    expect(onLogout).not.toHaveBeenCalled()
    expect(onUserChanged).not.toHaveBeenCalled()
    unsubscribe()
  })
})
