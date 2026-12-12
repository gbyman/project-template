import { afterEach, describe, expect, it, vi } from 'vitest'
import { broadcastAuthEvent, subscribeAuthSync } from './authSync'

class FakeBroadcastChannel {
  static channels = new Map<string, Set<FakeBroadcastChannel>>()
  readonly name: string
  private listeners = new Set<(event: MessageEvent) => void>()

  constructor(name: string) {
    this.name = name
    const set = FakeBroadcastChannel.channels.get(name) ?? new Set()
    set.add(this)
    FakeBroadcastChannel.channels.set(name, set)
  }

  addEventListener(_type: string, listener: (event: MessageEvent) => void) {
    this.listeners.add(listener)
  }

  removeEventListener(_type: string, listener: (event: MessageEvent) => void) {
    this.listeners.delete(listener)
  }

  postMessage(data: unknown) {
    for (const ch of FakeBroadcastChannel.channels.get(this.name) ?? []) {
      if (ch === this) continue
      for (const listener of ch.listeners) {
        listener({ data } as MessageEvent)
      }
    }
  }

  close() {
    FakeBroadcastChannel.channels.get(this.name)?.delete(this)
  }
}

describe('authSync', () => {
  afterEach(() => {
    FakeBroadcastChannel.channels.clear()
    vi.unstubAllGlobals()
  })

  it('propagates LOGOUT and USER_CHANGED across tabs via BroadcastChannel', () => {
    vi.stubGlobal('BroadcastChannel', FakeBroadcastChannel)
    const onLogout = vi.fn()
    const onUserChanged = vi.fn()

    const unsubscribe = subscribeAuthSync({ onLogout, onUserChanged })
    broadcastAuthEvent({ type: 'LOGOUT' })
    broadcastAuthEvent({ type: 'USER_CHANGED', userId: 7 })

    expect(onLogout).toHaveBeenCalledOnce()
    expect(onUserChanged).toHaveBeenCalledWith(7)

    unsubscribe()
    broadcastAuthEvent({ type: 'LOGOUT' })
    expect(onLogout).toHaveBeenCalledOnce()
  })

  it('receives events via storage fallback and ignores malformed payloads', () => {
    vi.stubGlobal('BroadcastChannel', undefined)
    const onLogout = vi.fn()
    const onUserChanged = vi.fn()
    const unsubscribe = subscribeAuthSync({ onLogout, onUserChanged })

    window.dispatchEvent(
      new StorageEvent('storage', {
        key: 'app.auth.sync.event',
        newValue: JSON.stringify({ type: 'USER_CHANGED', userId: 99, at: Date.now() }),
      }),
    )
    window.dispatchEvent(
      new StorageEvent('storage', {
        key: 'app.auth.sync.event',
        newValue: '{invalid-json',
      }),
    )
    window.dispatchEvent(
      new StorageEvent('storage', {
        key: 'other.key',
        newValue: JSON.stringify({ type: 'LOGOUT', at: Date.now() }),
      }),
    )

    expect(onUserChanged).toHaveBeenCalledWith(99)
    expect(onLogout).not.toHaveBeenCalled()
    unsubscribe()
  })
})
