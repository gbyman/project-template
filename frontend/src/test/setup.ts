import '@testing-library/jest-dom/vitest'
import { cleanup } from '@testing-library/react'
import { afterAll, afterEach, beforeAll } from 'vitest'
import { useAuthStore } from '@/shared/auth/authStore'
import { server } from './server'

// jsdom 에 없는 브라우저 API (Radix UI 의 Checkbox/Select/Popover 가 사용)
globalThis.ResizeObserver ??= class {
  observe() {}
  unobserve() {}
  disconnect() {}
}
Element.prototype.hasPointerCapture ??= () => false
Element.prototype.releasePointerCapture ??= () => {}
Element.prototype.scrollIntoView ??= () => {}

// 등록하지 않은 API 호출은 실패로 처리 → 테스트가 의도치 않은 요청을 보내면 바로 드러난다
// (MSW 3 에서 onUnhandledRequest → onUnhandledFrame 으로 이름 변경)
beforeAll(() => server.listen({ onUnhandledFrame: 'error' }))

afterEach(() => {
  cleanup()
  server.resetHandlers()
  localStorage.clear()
  useAuthStore.setState({ accessToken: null, user: null, status: 'initializing', loggedOut: false })
})

afterAll(() => server.close())
