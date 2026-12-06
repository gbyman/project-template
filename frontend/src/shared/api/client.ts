import axios, { AxiosError, type AxiosRequestConfig, type InternalAxiosRequestConfig } from 'axios'
import { env } from '@/shared/config/env'
import { newTraceId } from '@/shared/lib/utils'
import { useAuthStore, type TokenResponse } from '@/shared/auth/authStore'
import { ApiError, apiErrorFromBody, NETWORK_ERROR_MESSAGE, TRACE_ID_HEADER, type ApiResponse } from './types'

/**
 * 공통 axios 인스턴스
 *  1) X-Trace-Id 헤더 → BE 로그와 연결 (응답 traceId 로 장애 문의 대응)
 *  2) Authorization: Bearer {accessToken}
 *  3) 401 → refresh token(cookie)으로 1회 재발급 후 원요청 재시도 (동시 요청은 refresh 1번만)
 *  4) 모든 실패를 ApiError 로 정규화
 *  5) 403 A103(비밀번호 변경 필요) → 세션에 표시 → ProtectedRoute 가 /password 로 이동
 */
export const http = axios.create({
  baseURL: env.apiBaseUrl,
  timeout: 30_000,
  withCredentials: true, // refresh token cookie
})

// 인터셉터를 거치지 않는 refresh 전용 인스턴스 (무한루프 방지)
const authHttp = axios.create({ baseURL: env.apiBaseUrl, timeout: 10_000, withCredentials: true })

const AUTH_PATHS = ['/api/auth/login', '/api/auth/refresh', '/api/auth/logout']
/** 백엔드 CommonErrorCode.PASSWORD_CHANGE_REQUIRED */
const PASSWORD_CHANGE_REQUIRED = 'A103'

http.interceptors.request.use((config) => {
  config.headers.set(TRACE_ID_HEADER, newTraceId())
  const token = useAuthStore.getState().accessToken
  if (token) {
    config.headers.set('Authorization', `Bearer ${token}`)
  }
  return config
})

let refreshPromise: Promise<string> | null = null

/** access token 재발급. 동시에 여러 401 이 와도 refresh 요청은 1번만 보낸다 */
export function refreshAccessToken(): Promise<string> {
  if (!refreshPromise) {
    refreshPromise = authHttp
      .post<ApiResponse<TokenResponse>>('/api/auth/refresh', null, {
        headers: { [TRACE_ID_HEADER]: newTraceId() },
      })
      .then((res) => {
        const data = res.data.data!
        useAuthStore.getState().setSession(data.accessToken, data.user)
        return data.accessToken
      })
      .catch((e) => {
        useAuthStore.getState().clear()
        throw toApiError(e)
      })
      .finally(() => {
        refreshPromise = null
      })
  }
  return refreshPromise
}

type RetryableConfig = InternalAxiosRequestConfig & { _retry?: boolean }

http.interceptors.response.use(
  (res) => res,
  async (error: AxiosError<ApiResponse<unknown>>) => {
    const original = error.config as RetryableConfig | undefined
    const isAuthCall = AUTH_PATHS.some((p) => original?.url?.startsWith(p))

    if (error.response?.status === 401 && original && !original._retry && !isAuthCall) {
      original._retry = true
      // refresh 실패 → 그 에러로 reject, 로그인 화면으로 (ProtectedRoute 가 status 변화를 감지해 이동)
      const token = await refreshAccessToken()
      original.headers.set('Authorization', `Bearer ${token}`)
      return http(original)
    }
    const apiError = await toApiErrorAsync(error)
    if (apiError.status === 403 && apiError.code === PASSWORD_CHANGE_REQUIRED) {
      // 다른 탭에서 받은 토큰 등 - 화면 이동은 ProtectedRoute 가 store 변화를 보고 처리
      useAuthStore.getState().requirePasswordChange()
    }
    return Promise.reject(apiError)
  },
)

/** blob 응답(엑셀 다운로드 등)의 에러 바디는 JSON 으로 다시 파싱해야 한다 */
async function toApiErrorAsync(error: unknown): Promise<ApiError> {
  if (axios.isAxiosError(error) && error.response?.data instanceof Blob) {
    try {
      const body: unknown = JSON.parse(await error.response.data.text())
      return apiErrorFromBody(error.response.status, body, headerTraceId(error))
    } catch {
      /* JSON 아님 → 아래에서 HTTP 상태로 */
    }
  }
  return toApiError(error)
}

export function toApiError(error: unknown): ApiError {
  if (error instanceof ApiError) return error
  if (axios.isAxiosError(error)) {
    if (error.response) {
      return apiErrorFromBody(error.response.status, error.response.data, headerTraceId(error))
    }
    if (error.code === 'ECONNABORTED') {
      return new ApiError({ status: 0, code: 'TIMEOUT', message: '요청 시간이 초과되었습니다.' })
    }
    return new ApiError({ status: 0, code: 'NETWORK', message: NETWORK_ERROR_MESSAGE })
  }
  return new ApiError({ status: 0, code: 'UNKNOWN', message: (error as Error)?.message ?? '알 수 없는 오류' })
}

function headerTraceId(error: AxiosError): string | undefined {
  return error.response?.headers[TRACE_ID_HEADER.toLowerCase()]
}

// ---------------------------------------------------------------------------
// 얇은 헬퍼: ApiResponse 를 벗겨서 data 만 반환
// ---------------------------------------------------------------------------

const unwrap = <T>(res: { data: ApiResponse<T> }) => res.data.data as T

export const api = {
  get: <T>(url: string, config?: AxiosRequestConfig) => http.get<ApiResponse<T>>(url, config).then(unwrap<T>),
  post: <T>(url: string, body?: unknown, config?: AxiosRequestConfig) =>
    http.post<ApiResponse<T>>(url, body, config).then(unwrap<T>),
  put: <T>(url: string, body?: unknown, config?: AxiosRequestConfig) =>
    http.put<ApiResponse<T>>(url, body, config).then(unwrap<T>),
  patch: <T>(url: string, body?: unknown, config?: AxiosRequestConfig) =>
    http.patch<ApiResponse<T>>(url, body, config).then(unwrap<T>),
  delete: <T>(url: string, config?: AxiosRequestConfig) => http.delete<ApiResponse<T>>(url, config).then(unwrap<T>),
}
