-- 감사 로그 · 개인정보 접속기록 (개인정보의 안전성 확보조치 기준 "접속기록")
-- 추가만 허용: UPDATE·DELETE·TRUNCATE 는 트리거가 거부한다. 보관 기간이 지난 기록 삭제는 DBA 절차 (docs/DEPLOY.md)
-- 행마다 HMAC 체인(prev_hash → hash) - 관리자 화면 "무결성 확인" 이 다시 계산해 대조한다
CREATE TABLE audit_log (
    id             BIGSERIAL PRIMARY KEY,
    occurred_at    TIMESTAMP     NOT NULL,           -- KST LocalDateTime (마이크로초)
    actor_id       BIGINT,                           -- 로그인 실패·운영 명령은 null
    actor_login_id VARCHAR(100)  NOT NULL,           -- 로그인 실패는 입력한 아이디, 운영 명령은 'command'
    actor_role     VARCHAR(20),
    client_ip      VARCHAR(45),                      -- 운영 명령은 null
    trace_id       VARCHAR(64),
    action         VARCHAR(50)   NOT NULL,           -- AuditActions 코드
    target_type    VARCHAR(50),
    target_ids     VARCHAR(2000),                    -- 정보주체·대상 식별자 (쉼표, 최대 100개)
    target_count   INTEGER,
    reason         VARCHAR(500),                     -- 개인정보 다운로드 사유
    result         VARCHAR(10)   NOT NULL,           -- SUCCESS / FAILURE
    error_code     VARCHAR(20),
    detail         VARCHAR(1000),                    -- 검색 조건 등 (마스킹 후)
    prev_hash      VARCHAR(64)   NOT NULL,
    hash           VARCHAR(64)   NOT NULL
);

CREATE INDEX idx_audit_log_occurred_at ON audit_log (occurred_at);
CREATE INDEX idx_audit_log_actor ON audit_log (actor_login_id, occurred_at);
CREATE INDEX idx_audit_log_action ON audit_log (action, occurred_at);

CREATE FUNCTION audit_log_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'audit_log 는 추가만 할 수 있습니다 (%)', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER audit_log_no_update_delete
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION audit_log_append_only();

CREATE TRIGGER audit_log_no_truncate
    BEFORE TRUNCATE ON audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION audit_log_append_only();
