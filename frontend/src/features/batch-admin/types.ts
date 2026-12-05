/*
 * 배치 관리 타입 (백엔드 batch.dto.BatchDtos · BatchParam 과 같은 모양).
 * `npm run gen:api` 로 생성한 schema.d.ts 의 타입으로 바꿔도 된다.
 */
export type BatchParamType = 'STRING' | 'LONG' | 'DATE'

/** 배치가 선언한 입력값 (백엔드 BatchParam). defaultValue 는 문자열 (LONG 은 숫자, DATE 는 yyyy-MM-dd) */
export interface BatchParam {
  name: string
  label: string
  description: string
  type: BatchParamType
  required: boolean
  defaultValue: string | null
  min: number | null
  max: number | null
}

/** 실행 가능한 배치. jobName = Spring Batch Job 이름 (이력의 배치 이름) */
export interface BatchJobInfo {
  name: string
  label: string
  description: string
  jobName: string
  parameters: BatchParam[]
  running: boolean
}

/** Spring Batch BatchStatus */
export const BATCH_STATUSES = [
  'COMPLETED',
  'STARTING',
  'STARTED',
  'STOPPING',
  'STOPPED',
  'FAILED',
  'ABANDONED',
  'UNKNOWN',
] as const
export type BatchStatus = (typeof BATCH_STATUSES)[number]

export const BATCH_STATUS_LABEL: Record<BatchStatus, string> = {
  COMPLETED: '완료',
  STARTING: '시작 중',
  STARTED: '실행 중',
  STOPPING: '중지 중',
  STOPPED: '중지됨',
  FAILED: '실패',
  ABANDONED: '폐기',
  UNKNOWN: '알 수 없음',
}

/** 서버가 붙이는 실행 값 - 다시 실행할 때 보내지 않는다 (백엔드 BatchParams.RESERVED) */
export const RESERVED_PARAMS: readonly string[] = ['requestedAt', 'requestedBy']

/** 실행 중으로 보는 상태 (백엔드 BatchAdminService.RUNNING_STATUSES) */
export const RUNNING_STATUSES: readonly BatchStatus[] = ['STARTING', 'STARTED', 'STOPPING']

export function isRunning(status: BatchStatus): boolean {
  return RUNNING_STATUSES.includes(status)
}

/** 이력 행. manualName 이 있으면 다시 실행 가능, requestedBy 가 없으면 정기 실행 */
export interface BatchExecutionRow {
  id: number
  jobName: string
  manualName: string | null
  status: BatchStatus
  exitCode: string | null
  createTime: string
  startTime: string | null
  endTime: string | null
  elapsedMs: number | null
  requestedBy: string | null
  parameters: Record<string, string>
}

export interface BatchStepRow {
  name: string
  status: BatchStatus
  readCount: number
  writeCount: number
  filterCount: number
  skipCount: number
  commitCount: number
  rollbackCount: number
  startTime: string | null
  endTime: string | null
  exitMessage: string | null
}

export interface BatchExecutionDetail {
  execution: BatchExecutionRow
  exitMessage: string | null
  lastUpdated: string | null
  steps: BatchStepRow[]
}

/** 이력 검색 조건 - to 는 화면에서 고른 끝 날짜(포함). API 로는 다음 날을 toExclusive 로 보낸다 */
export interface BatchExecutionSearch {
  jobName?: string
  status?: BatchStatus
  from?: string
  to?: string
}
