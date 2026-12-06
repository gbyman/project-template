/*
 * 감사 로그 타입 (백엔드 AuditLogDtos 와 같은 모양).
 * `npm run gen:api` 로 생성한 schema.d.ts 의 타입으로 바꿔도 된다.
 */

/** 백엔드 AuditActions 와 같은 코드. 고객사 코드는 라벨이 없으면 코드 그대로 보인다 */
export const AUDIT_ACTION_LABEL: Record<string, string> = {
  LOGIN: '로그인',
  LOGOUT: '로그아웃',
  PASSWORD_CHANGE: '비밀번호 변경',
  USER_CREATE: '사용자 등록',
  USER_PASSWORD_RESET: '비밀번호 초기화',
  USER_DISABLE: '사용 중지',
  USER_ENABLE: '다시 사용',
  USER_UNLOCK: '잠금 해제',
  USER_ROLE_CHANGE: '권한 변경',
  PERSONAL_DATA_VIEW: '개인정보 조회',
  PERSONAL_DATA_DOWNLOAD: '개인정보 다운로드',
  FILE_DOWNLOAD: '첨부 다운로드',
  BATCH_RUN: '배치 실행',
  BATCH_RECOVER: '배치 정리',
  AUDIT_LOG_VIEW: '감사 로그 조회',
  AUDIT_LOG_VERIFY: '무결성 확인',
  ADMIN_COMMAND: '운영 명령',
  ACCESS_DENIED: '접근 거부',
}

export const AUDIT_ACTIONS = Object.keys(AUDIT_ACTION_LABEL)

export function actionLabel(code: string): string {
  return AUDIT_ACTION_LABEL[code] ?? code
}

export const AUDIT_RESULTS = ['SUCCESS', 'FAILURE'] as const
export type AuditResult = (typeof AUDIT_RESULTS)[number]

export const AUDIT_RESULT_LABEL: Record<AuditResult, string> = {
  SUCCESS: '성공',
  FAILURE: '실패',
}

export interface AuditLogRow {
  id: number
  occurredAt: string
  actorLoginId: string
  actorRole: string | null
  clientIp: string | null
  traceId: string | null
  action: string
  targetType: string | null
  targetIds: string | null
  targetCount: number | null
  reason: string | null
  result: AuditResult
  errorCode: string | null
  detail: string | null
}

/** 검색 조건 - to 는 화면에서 고른 끝 날짜(포함). API 로는 다음 날을 toExclusive 로 보낸다 */
export interface AuditLogSearch {
  from: string
  to: string
  actor?: string
  action?: string
  result?: AuditResult
  target?: string
}

export interface AuditVerifyResult {
  checked: number
  valid: boolean
  firstBrokenId: number | null
}
