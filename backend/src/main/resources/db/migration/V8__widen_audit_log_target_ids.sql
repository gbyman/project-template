-- 목록 감사(한 페이지 최대 1000건)의 대상 아이디를 자르지 않고 모두 남긴다 (VARCHAR(2000) 이면 약 100개에서 잘려 정보주체가 빠졌다)
-- VARCHAR → TEXT 는 데이터를 다시 쓰지 않는 변경이라 append-only 트리거(행 UPDATE)와 무관하다
ALTER TABLE audit_log ALTER COLUMN target_ids TYPE TEXT;
