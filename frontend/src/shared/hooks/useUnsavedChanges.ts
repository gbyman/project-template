import { useCallback, useEffect } from 'react'
import { useBlocker } from 'react-router'

export interface UnsavedChangesGuard {
  /** 라우트 이동이 차단되어 확인 모달을 띄워야 하는 상태 */
  blocked: boolean
  /** 차단된 이동을 그대로 진행 */
  proceed: () => void
  /** 이동을 취소하고 현재 화면에 머무름 */
  reset: () => void
}

/**
 * 작성 중인 폼 이탈 방지 훅 (브라우저 새로고침/탭 닫기 + React Router 내부 이동).
 * Data Router(createBrowserRouter / createMemoryRouter) 환경에서 동작하며,
 * 반환값을 <UnsavedChangesDialog /> 에 넘겨 커스텀 확인 모달을 띄운다.
 */
export function useUnsavedChanges(when: boolean): UnsavedChangesGuard {
  useEffect(() => {
    if (!when) return
    const handleBeforeUnload = (event: BeforeUnloadEvent) => {
      event.preventDefault()
      // preventDefault 만으로 확인창을 띄우지 않는 구형 브라우저 호환 (모든 브라우저 지원)
      // eslint-disable-next-line @typescript-eslint/no-deprecated
      event.returnValue = ''
    }
    window.addEventListener('beforeunload', handleBeforeUnload)
    return () => window.removeEventListener('beforeunload', handleBeforeUnload)
  }, [when])

  const blocker = useBlocker(({ currentLocation, nextLocation }) => {
    if (!when) return false
    return (
      currentLocation.pathname !== nextLocation.pathname ||
      currentLocation.search !== nextLocation.search ||
      currentLocation.hash !== nextLocation.hash
    )
  })

  const proceed = useCallback(() => {
    if (blocker.state === 'blocked') {
      blocker.proceed()
    }
  }, [blocker])

  const reset = useCallback(() => {
    if (blocker.state === 'blocked') {
      blocker.reset()
    }
  }, [blocker])

  return {
    blocked: blocker.state === 'blocked',
    proceed,
    reset,
  }
}
