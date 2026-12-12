import axios, { AxiosError, type AxiosRequestConfig, type InternalAxiosRequestConfig } from 'axios'
import { env } from '@/shared/config/env'
import { newTraceId } from '@/shared/lib/utils'
import { useAuthStore, type TokenResponse } from '@/shared/auth/authStore'
import {
  ApiError,
  apiErrorFromBody,
  DEFAULT_ERROR_MESSAGE,
  NETWORK_ERROR_MESSAGE,
  TRACE_ID_HEADER,
  type ApiResponse,
} from './types'

/**
 * 공통 axios 인스턴스
 *  1) X-Trace-Id 헤더 → BE 로그와 연결 (응답 traceId 로 장애 문의 대응)
 *  2) Authorization: Bearer {accessToken}
 *  3) 401 → refresh token(cookie)으로 1회 재발급 후 원요청 재시도 (동시 요청은 refresh 1번만)
 *  4) 모든 실패를 ApiError 로 정규화
 *  5) 403 A103(비밀번호 변경 필요) → 세션에 표시 → ProtectedRoute 가 /password 로 이동 (onApiError, SSE 도 같이 쓴다)
 * 로그인·refresh·로그아웃은 access token 을 쓰지 않으므로 postWithoutToken 으로 (인터셉터 없음)
 */
export const http = axios.create({
  baseURL: env.apiBaseUrl,
  timeout: 30_000,
  withCredentials: true, // refresh token cookie
})

// 인터셉터를 거치지 않는 인증 API 전용 인스턴스 (401 → refresh 무한루프 방지, 만료 토큰을 보내지 않음)
const authHttp = axios.create({ baseURL: env.apiBaseUrl, timeout: 10_000, withCredentials: true })

/** 토큰 없이 부르는 인증 API (로그인·refresh·로그아웃) - Authorization 헤더 없음, 401 이어도 refresh 하지 않는다 */
export function postWithoutToken<T>(url: string, body?: unknown): Promise<T> {
  return authHttp
    .post<ApiResponse<T>>(url, body, { headers: { [TRACE_ID_HEADER]: newTraceId() } })
    .then(unwrap<T>, (e: unknown) => Promise.reject(toApiError(e)))
}

/** refresh 도중 로그아웃된 경우 (프론트 전용 코드) */
const SESSION_ENDED = 'SESSION_ENDED'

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

/** refresh 실패가 "세션 끝"(토큰 거부 401·403)인지 - 아니면 일시 장애라 다시 시도할 수 있다 */
export function isSessionRejected(error: unknown): boolean {
  return error instanceof ApiError && (error.status === 401 || error.status === 403)
}

/** access token 재발급. 동시에 여러 401 이 와도 refresh 요청은 1번만 보낸다 */
export function refreshAccessToken(): Promise<string> {
  if (!refreshPromise) {
    const startedEpoch = useAuthStore.getState().sessionEpoch
    refreshPromise = postWithoutToken<TokenResponse>('/api/auth/refresh')
      .then((data) => {
        if (useAuthStore.getState().sessionEpoch !== startedEpoch) {
          // refresh 중에 로그아웃(세션 삭제)됐다 - 늦게 온 응답으로 세션을 되살리지 않는다
          throw new ApiError({ status: 401, code: SESSION_ENDED, message: '로그아웃되었습니다.' })
        }
        useAuthStore.getState().setSession(data.accessToken, data.user)
        return data.accessToken
      })
      .catch((e: unknown) => {
        // 서버가 refresh token 을 거부했을 때만 세션을 끝낸다. 네트워크 오류·5xx(배포 중 재시작 등)는 cookie 가 아직 유효하다.
        // refresh 중에 세션이 이미 바뀌었으면(로그아웃·다른 로그인) 건드리지 않는다 - 로그아웃 표시나 새 세션을 지우게 된다
        if (isSessionRejected(e) && useAuthStore.getState().sessionEpoch === startedEpoch) {
          useAuthStore.getState().clear()
        }
        throw e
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

    if (error.response?.status === 401 && original && !original._retry) {
      original._retry = true
      // 다른 요청이 이미 갱신했으면(보낸 토큰 ≠ 지금 토큰) refresh token 을 또 회전하지 않고 새 토큰으로 다시 보낸다.
      // refresh 실패 → 그 에러로 reject, 로그인 화면으로 (ProtectedRoute 가 status 변화를 감지해 이동)
      const current = useAuthStore.getState().accessToken
      const token =
        current && original.headers.get('Authorization') !== `Bearer ${current}` ? current : await refreshAccessToken()
      original.headers.set('Authorization', `Bearer ${token}`)
      return http(original)
    }
    const apiError = await toApiErrorAsync(error)
    onApiError(apiError)
    return Promise.reject(apiError)
  },
)

/** 전송 방식(axios·SSE)과 상관없이 에러 응답에 공통으로 반응한다 */
export function onApiError(error: ApiError): void {
  if (error.status === 403 && error.code === PASSWORD_CHANGE_REQUIRED) {
    // 다른 탭에서 받은 토큰 등 - 화면 이동은 ProtectedRoute 가 store 변화를 보고 처리
    useAuthStore.getState().requirePasswordChange()
  }
}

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
  // 코드 오류(TypeError 등)의 메시지는 사용자에게 보이지 않는다 - 개발자 도구에만 남긴다
  console.error('[api] unexpected error', error)
  return new ApiError({ status: 0, code: 'UNKNOWN', message: DEFAULT_ERROR_MESSAGE })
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
