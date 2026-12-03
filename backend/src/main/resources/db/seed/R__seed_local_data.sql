-- =========================================================
-- 로컬 전용 샘플 데이터 (application-local.yml 에서만 db/seed 위치를 포함)
-- Repeatable migration: 내용이 바뀌면 다시 실행되므로 반드시 멱등(ON CONFLICT / NOT EXISTS)하게 작성
--
-- 계정: admin / Admin1234!   (ADMIN)
--       user  / User1234!    (USER)
-- =========================================================

INSERT INTO users (login_id, password, name, email, role)
VALUES ('admin', '{bcrypt}$2b$10$WXPBoKIGAxke5tPiMhIJGu1lSceXk5AlGakjidQFOmysS.Hno1AhS', '관리자', 'admin@example.com', 'ADMIN'),
       ('user',  '{bcrypt}$2b$10$cA4le39NlusCmdS6MWJF9OzBIF242Pol4gcwovLnx/x/jYcT4TkGK', '홍길동', 'user@example.com',  'USER')
ON CONFLICT (login_id) DO NOTHING;

-- >>> sample  (make remove-samples 가 이 블록을 지운다)
-- 공지 120건: 최근 1년 100건 + 2년 전 20건(보관 배치 대상)
INSERT INTO notice (title, content, category, pinned, view_count, created_at, created_by, updated_at, updated_by)
SELECT '샘플 공지사항 #' || g,
       '샘플 공지 본문입니다. (' || g || ')',
       (ARRAY ['GENERAL', 'SYSTEM', 'EVENT'])[1 + (g % 3)],
       g <= 3,
       (g * 37) % 500,
       now() - (g || ' days')::interval,
       'system',
       now() - (g || ' days')::interval,
       'system'
  FROM generate_series(1, 100) AS g
 WHERE NOT EXISTS (SELECT 1 FROM notice);

INSERT INTO notice (title, content, category, pinned, view_count, created_at, created_by, updated_at, updated_by)
SELECT '오래된 공지 #' || g,
       '보관 배치(noticeArchiveJob) 테스트용 데이터',
       'GENERAL',
       FALSE,
       0,
       now() - interval '2 years' - (g || ' days')::interval,
       'system',
       now() - interval '2 years',
       'system'
  FROM generate_series(1, 20) AS g
 WHERE (SELECT count(*) FROM notice) = 100;
-- <<< sample
