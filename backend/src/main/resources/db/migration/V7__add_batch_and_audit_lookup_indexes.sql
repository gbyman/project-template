-- 관리 화면 조회용 인덱스 (배치 관리·감사 로그).
-- 1) 실행 상세의 단계 조회·마지막 갱신 시각(BatchQueryMapper#findSteps·findExecution)과 Spring Batch 자체 단계 조회.
--    V2 기본 스키마는 외래키에 인덱스가 없어 실행이 쌓일수록 단계 테이블 전체를 읽는다.
CREATE INDEX IF NOT EXISTS idx_batch_step_execution_job_execution
    ON BATCH_STEP_EXECUTION (JOB_EXECUTION_ID);

-- 2) 실행 중인 Job 찾기(BatchQueryMapper#findRunningJobNames - 목록 폴링마다 호출).
--    거의 모든 행이 COMPLETED 라 실행 중 행만 담는 부분 인덱스는 늘 작다.
CREATE INDEX IF NOT EXISTS idx_batch_job_execution_running
    ON BATCH_JOB_EXECUTION (JOB_INSTANCE_ID)
    WHERE STATUS IN ('STARTING', 'STARTED', 'STOPPING');

-- 3) 무결성 확인의 기간 → id 범위(AuditLogMapper#idRange)를 테이블을 읽지 않고 인덱스만으로 구한다.
DROP INDEX IF EXISTS idx_audit_log_occurred_at;
CREATE INDEX idx_audit_log_occurred_at ON audit_log (occurred_at) INCLUDE (id);
