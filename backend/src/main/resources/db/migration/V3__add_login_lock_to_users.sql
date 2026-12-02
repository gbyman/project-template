-- =========================================================
-- V3: 로그인 무차별 대입 방지 (연속 실패 시 계정 일시 잠금)
-- =========================================================
ALTER TABLE users
    ADD COLUMN failed_login_count INT       NOT NULL DEFAULT 0,
    ADD COLUMN locked_until       TIMESTAMP;

COMMENT ON COLUMN users.failed_login_count IS '연속 로그인 실패 횟수 (성공 또는 잠금 시 0)';
COMMENT ON COLUMN users.locked_until IS '이 시각까지 로그인 차단';
