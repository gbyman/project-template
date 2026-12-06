import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { api } from '@/shared/api/client'
import { useInvalidatingMutation } from '@/shared/api/query'
import { downloadFile } from '@/shared/lib/download'
import { cleanParams } from '@/shared/lib/utils'
import type { PageParams, PageResponse } from '@/shared/api/types'
import type { UserCreateForm, UserRole, UserRow, UserSearch } from './types'

/** 사용자 관리 (ADMIN) - 모든 변경 후 목록을 다시 읽는다 */
export const userAdminKeys = {
  all: ['admin-users'] as const,
  list: (search: UserSearch, page: PageParams) => [...userAdminKeys.all, 'list', search, page] as const,
}

const BASE = '/api/admin/users'


export function useUserList(search: UserSearch, page: PageParams) {
  return useQuery({
    queryKey: userAdminKeys.list(search, page),
    queryFn: () => api.get<PageResponse<UserRow>>(BASE, { params: cleanParams({ ...search, ...page }) }),
    placeholderData: keepPreviousData,
  })
}

export function useCreateUser() {
  return useInvalidatingMutation(userAdminKeys.all, (form: UserCreateForm) => api.post<number>(BASE, cleanParams(form)))
}

export function useResetUserPassword() {
  return useInvalidatingMutation(userAdminKeys.all, ({ loginId, password }: { loginId: string; password: string }) =>
    api.post<void>(`${BASE}/${encodeURIComponent(loginId)}/reset-password`, { password }),
  )
}

export function useDisableUser() {
  return useInvalidatingMutation(userAdminKeys.all, (loginId: string) => api.post<void>(`${BASE}/${encodeURIComponent(loginId)}/disable`))
}

export function useEnableUser() {
  return useInvalidatingMutation(userAdminKeys.all, (loginId: string) => api.post<void>(`${BASE}/${encodeURIComponent(loginId)}/enable`))
}

export function useUnlockUser() {
  return useInvalidatingMutation(userAdminKeys.all, (loginId: string) => api.post<void>(`${BASE}/${encodeURIComponent(loginId)}/unlock`))
}

/** 권한 변경 - 대상은 다시 로그인해야 새 권한이 반영된다 (백엔드가 refresh token 폐기) */
export function useChangeUserRole() {
  return useInvalidatingMutation(userAdminKeys.all, ({ loginId, role }: { loginId: string; role: UserRole }) =>
    api.patch<void>(`${BASE}/${encodeURIComponent(loginId)}/role`, { role }),
  )
}

/** 사용자 목록 엑셀 (개인정보 다운로드) - 사유 필수, 현재 검색 조건 기준 전체 */
export function downloadUserExcel(search: UserSearch, reason: string) {
  return downloadFile(`${BASE}/excel`, cleanParams(search), 'users.xlsx', { reason })
}
