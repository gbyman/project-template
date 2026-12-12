import type { ReactNode } from 'react'
import { useAuthStore } from '@/shared/auth/authStore'
import { hasAnyRole } from '@/shared/auth/permissions'

interface Props {
  /** 허용할 역할 (단일 문자열 또는 배열). 하나라도 일치하면 children 을 렌더링한다. */
  roles: string | readonly string[]
  /** 권한이 없을 때 대신 렌더링할 요소 (기본: null) */
  fallback?: ReactNode
  children: ReactNode
}

/**
 * 역할 기반 조건부 렌더링 컴포넌트 (UI 표시 제어용 — 실제 권한 검증은 백엔드에서 강제).
 * <pre>
 * &lt;Can roles="ADMIN"&gt;&lt;Button&gt;삭제&lt;/Button&gt;&lt;/Can&gt;
 * &lt;Can roles={['ADMIN', 'MANAGER']} fallback={&lt;span&gt;권한 없음&lt;/span&gt;}&gt;...&lt;/Can&gt;
 * </pre>
 */
export function Can({ roles, fallback = null, children }: Props) {
  const user = useAuthStore((s) => s.user)
  const allowed = typeof roles === 'string' ? [roles] : roles
  return hasAnyRole(user, allowed) ? <>{children}</> : <>{fallback}</>
}
