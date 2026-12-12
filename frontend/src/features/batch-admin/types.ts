/*
 * 배치 관리 타입 - 응답 모양은 `npm run gen:api` 로 생성한 schema.d.ts (백엔드 BatchDtos · BatchParam) 에서 가져온다.
 */
import type { components } from '@/shared/api/schema'

type Schemas = components['schemas']

/** 배치가 선언한 입력값 (백엔드 BatchParam). defaultValue 는 문자열 (LONG 은 숫자, DATE 는 yyyy-MM-dd) */
export type BatchParam = Schemas['BatchParam']
export type BatchParamType = BatchParam['type']

/** 실행 가능한 배치. jobName = Spring Batch Job 이름 (이력의 배치 이름) */
export type BatchJobInfo = Schemas['BatchJobInfo']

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

/** 이력 행. manualName 이 있으면 다시 실행 가능, requestedBy 가 없으면 정기 실행. status 는 BatchStatus 로 좁힌다 */
export type BatchExecutionRow = Omit<Schemas['BatchExecutionRow'], 'status'> & { status: BatchStatus }

export type BatchStepRow = Omit<Schemas['BatchStepRow'], 'status'> & { status: BatchStatus }

export type BatchExecutionDetail = Omit<Schemas['BatchExecutionDetail'], 'execution' | 'steps'> & {
  execution: BatchExecutionRow
  steps: BatchStepRow[]
}

/** 이력 검색 조건 - to 는 화면에서 고른 끝 날짜(포함). API 로는 다음 날을 toExclusive 로 보낸다 */
export interface BatchExecutionSearch {
  jobName?: string
  status?: BatchStatus
  from?: string
  to?: string
}
