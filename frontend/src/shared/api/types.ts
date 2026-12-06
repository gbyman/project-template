/**
 * 백엔드 공통 응답 계약 (com.project.template.common.api.ApiResponse / PageResponse 와 1:1).
 * 도메인 DTO 타입은 가능하면 `npm run gen:api` 로 생성된 schema.d.ts 에서 가져온다.
 */
export interface FieldErrorDetail {
  field: string
  rejectedValue?: unknown
  reason: string
}

export interface ErrorBody {
  code: string
  message: string
  fieldErrors?: FieldErrorDetail[]
}

export interface ApiResponse<T> {
  success: boolean
  data?: T
  error?: ErrorBody
  traceId?: string
  timestamp: string
}

export interface PageResponse<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export interface PageParams {
  page: number
  size: number
  sort?: string
  direction?: 'ASC' | 'DESC'
}

/** 모든 API 실패를 이 타입으로 통일 (axios interceptor 에서 변환) */
export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly traceId?: string
  readonly fieldErrors: FieldErrorDetail[]

  constructor(params: {
    status: number
    code: string
    message: string
    traceId?: string
    fieldErrors?: FieldErrorDetail[]
  }) {
    super(params.message)
    this.name = 'ApiError'
    this.status = params.status
    this.code = params.code
    this.traceId = params.traceId
    this.fieldErrors = params.fieldErrors ?? []
  }

  /** 사용자에게 보여줄 메시지 (문의 시 traceId 전달 유도) */
  get displayMessage(): string {
    return this.traceId ? `${this.message} (문의코드: ${this.traceId})` : this.message
  }
}

export const isApiError = (e: unknown): e is ApiError => e instanceof ApiError
