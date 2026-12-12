-- 첨부파일 확정 상태 (TEMP: 업로드 직후 임시, CONFIRMED: 업무 엔티티에 연결됨)
-- 기존 행은 이미 업무에 연결됐을 수 있으므로 CONFIRMED 로 유지한다.
ALTER TABLE attachment
    ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'CONFIRMED';

CREATE INDEX idx_attachment_temp_created
    ON attachment (created_at)
    WHERE status = 'TEMP';
