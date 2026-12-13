import axios, { AxiosError, type AxiosRequestConfig, type InternalAxiosRequestConfig } from 'axios'
import { env } from '@/shared/config/env'
import { newTraceId } from '@/shared/lib/utils'
import { useAuthStore, type TokenResponse } from '@/shared/auth/authStore'
import { API } from './endpoints'
import {
  ApiError,
  apiErrorFromBody,
  CANCELED,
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

/** 백엔드 CommonErrorCode.PASSWORD_CHANGE_REQUIRED */
const PASSWORD_CHANGE_REQUIRED = 'A103'

type RetryableConfig = InternalAxiosRequestConfig & { _retry?: boolean; _sessionEpoch?: number }

function sessionEnded() {
  return new ApiError({ status: 401, code: 'SESSION_ENDED', message: '이전 세션이 종료되었습니다.' })
}

export function assertCurrentSession(epoch: number) {
  if (useAuthStore.getState().sessionEpoch !== epoch) throw sessionEnded()
}

http.interceptors.request.use((config) => {
  const request = config as RetryableConfig
  const { accessToken, sessionEpoch } = useAuthStore.getState()
  request._sessionEpoch ??= sessionEpoch
  assertCurrentSession(request._sessionEpoch)
  config.headers.set(TRACE_ID_HEADER, newTraceId())
  if (accessToken) {
    config.headers.set('Authorization', `Bearer ${accessToken}`)
  }
  return config
})

let pendingRefresh: { epoch: number; promise: Promise<string> } | undefined

/** 로그아웃 요청에 갱신된 쿠키가 실리도록 이미 시작한 갱신의 응답을 기다린다. */
export async function waitForPendingRefresh(): Promise<void> {
  await pendingRefresh?.promise.catch(() => {})
}

/** refresh 실패가 "세션 끝"(토큰 거부 401·403)인지 - 아니면 일시 장애라 다시 시도할 수 있다 */
export function isSessionRejected(error: unknown): boolean {
  return error instanceof ApiError && (error.status === 401 || error.status === 403)
}

/** access token 재발급. 동시에 여러 401 이 와도 refresh 요청은 1번만 보낸다 */
export function refreshAccessToken(): Promise<string> {
  const { sessionEpoch, loggedOut } = useAuthStore.getState()
  if (loggedOut) return Promise.reject(sessionEnded())
  if (pendingRefresh?.epoch === sessionEpoch) return pendingRefresh.promise

  const promise = postWithoutToken<TokenResponse>(API.auth.refresh)
    .then((data) => {
      assertCurrentSession(sessionEpoch)
      useAuthStore.getState().setSession(data.accessToken, data.user, { refresh: true })
      return data.accessToken
    })
    .catch((error: unknown) => {
      assertCurrentSession(sessionEpoch)
      // 서버가 거부했을 때만 세션을 끝낸다. 일시적인 네트워크 오류·5xx에는 쿠키가 유효할 수 있다.
      if (isSessionRejected(error)) useAuthStore.getState().clear()
      throw error
    })
    .finally(() => {
      if (pendingRefresh?.promise === promise) pendingRefresh = undefined
    })
  pendingRefresh = { epoch: sessionEpoch, promise }
  return promise
}

http.interceptors.response.use(
  (res) => res,
  async (error: AxiosError<ApiResponse<unknown>>) => {
    const original = error.config as RetryableConfig | undefined
    const epoch = original?._sessionEpoch
    if (epoch !== undefined) assertCurrentSession(epoch)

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
    if (epoch !== undefined) assertCurrentSession(epoch)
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
  if (axios.isCancel(error)) {
    return new ApiError({ status: 0, code: CANCELED, message: '요청이 취소되었습니다.' })
  }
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
