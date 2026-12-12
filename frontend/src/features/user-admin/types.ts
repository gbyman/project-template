import type { paths } from '@/shared/api/schema'

export const USER_ADMIN_PATH = '/api/admin/users'
type UserListEnvelope = paths[typeof USER_ADMIN_PATH]['get']['responses'][200]['content']['application/json']
export type UserList = NonNullable<UserListEnvelope['data']>
export type UserRow = UserList['content'][number]
export type UserRole = UserRow['role']

export const USER_ROLES = ['USER', 'ADMIN'] as const satisfies readonly UserRole[]

export const ROLE_LABEL: Record<UserRole, string> = {
  USER: '사용자',
  ADMIN: '관리자',
}

export { LOGIN_ID_MESSAGE, LOGIN_ID_PATTERN } from '@/shared/auth/loginId'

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
