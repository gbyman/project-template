/*
 * 사용자 관리 타입 (백엔드 UserAdminDtos 와 같은 모양).
 * `npm run gen:api` 로 생성한 schema.d.ts 의 타입으로 바꿔도 된다.
 */
export const USER_ROLES = ['USER', 'ADMIN'] as const
export type UserRole = (typeof USER_ROLES)[number]

export const ROLE_LABEL: Record<UserRole, string> = {
  USER: '사용자',
  ADMIN: '관리자',
}

export { LOGIN_ID_MESSAGE, LOGIN_ID_PATTERN } from '@/shared/auth/loginId'

export interface UserRow {
  id: number
  loginId: string
  name: string
  email: string | null
  role: UserRole
  enabled: boolean
  locked: boolean
  passwordChangeRequired: boolean
  createdAt: string
}

export interface UserSearch {
  keyword?: string
  role?: UserRole
  enabled?: boolean
}

export interface UserCreateForm {
  loginId: string
  name: string
  email?: string
  role: UserRole
  password: string
}
