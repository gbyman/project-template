-- 배치 실행 이력 화면(관리자 '배치 관리') 조회용 인덱스.
-- Spring Batch 기본 스키마(V2)는 외래키에 인덱스를 두지 않아, 실행이 쌓이면 파라미터 조회(requestedBy·실행 값)가 테이블 전체를 읽는다.
CREATE INDEX IF NOT EXISTS idx_batch_job_execution_params_execution
    ON BATCH_JOB_EXECUTION_PARAMS (JOB_EXECUTION_ID);
