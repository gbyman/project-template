import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { api } from '@/shared/api/client'
import { useInvalidatingMutation } from '@/shared/api/query'
import { downloadFile } from '@/shared/lib/download'
import { cleanParams } from '@/shared/lib/utils'
import type { PageParams } from '@/shared/api/types'
import { USER_ADMIN_PATH, type UserCreateForm, type UserList, type UserRole, type UserSearch } from './types'

/** 사용자 관리 (ADMIN) - 모든 변경 후 목록을 다시 읽는다 */
export const userAdminKeys = {
  all: ['admin-users'] as const,
  lists: () => [...userAdminKeys.all, 'list'] as const,
  list: (search: UserSearch, page: PageParams) => [...userAdminKeys.all, 'list', search, page] as const,
}

export function useUserList(search: UserSearch, page: PageParams) {
  return useQuery({
    queryKey: userAdminKeys.list(search, page),
    queryFn: () => api.get<UserList>(USER_ADMIN_PATH, { params: cleanParams({ ...search, ...page }) }),
    placeholderData: keepPreviousData,
  })
}

export function useCreateUser() {
  return useInvalidatingMutation(userAdminKeys.all, (form: UserCreateForm) =>
    api.post<number>(USER_ADMIN_PATH, cleanParams(form)),
  )
}

export function useResetUserPassword() {
  return useInvalidatingMutation(
    userAdminKeys.all,
    ({ loginId, password }: { loginId: string; password: string }) =>
      api.post<void>(`${USER_ADMIN_PATH}/${encodeURIComponent(loginId)}/reset-password`, { password }),
  )
}

/** 사용 중지 · 다시 사용 · 잠금 해제 */
export type UserAction = 'disable' | 'enable' | 'unlock'

export function useUserAction() {
  return useInvalidatingMutation(
    userAdminKeys.all,
    ({ loginId, action }: { loginId: string; action: UserAction }) =>
      api.post<void>(`${USER_ADMIN_PATH}/${encodeURIComponent(loginId)}/${action}`),
  )
}

/** 권한 변경 - 대상은 다시 로그인해야 새 권한이 반영된다 (백엔드가 refresh token 폐기) */
export function useChangeUserRole() {
  return useInvalidatingMutation(
    userAdminKeys.all,
    ({ loginId, role }: { loginId: string; role: UserRole }) =>
      api.patch<void>(`${USER_ADMIN_PATH}/${encodeURIComponent(loginId)}/role`, { role }),
  )
}

/** 사용자 목록 엑셀 (개인정보 다운로드) - 사유 필수, 현재 검색 조건 기준 전체 */
export function downloadUserExcel(search: UserSearch, reason: string) {
  return downloadFile(`${USER_ADMIN_PATH}/excel`, cleanParams(search), 'users.xlsx', { reason })
}
