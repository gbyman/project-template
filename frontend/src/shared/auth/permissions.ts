import type { AuthUser } from './authStore'

/** 사용자가 지정한 단일 역할을 가지고 있는지 확인한다 */
export function hasRole(user: AuthUser | null, role: string): boolean {
  return Boolean(user && user.role === role)
}

/** 사용자가 지정한 역할 목록 중 하나 이상을 가지고 있는지 확인한다 */
export function hasAnyRole(user: AuthUser | null, roles: readonly string[]): boolean {
  return Boolean(user && roles.includes(user.role))
}
