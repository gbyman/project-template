INSERT INTO users (login_id, password, name, email, role)
VALUES ('admin', '{bcrypt}$2b$10$WXPBoKIGAxke5tPiMhIJGu1lSceXk5AlGakjidQFOmysS.Hno1AhS', '관리자', 'admin@example.com', 'ADMIN'),
       ('user',  '{bcrypt}$2b$10$cA4le39NlusCmdS6MWJF9OzBIF242Pol4gcwovLnx/x/jYcT4TkGK', '홍길동', 'user@example.com',  'USER')
ON DUPLICATE KEY UPDATE login_id = users.login_id;

-- >>> sample
INSERT INTO notice(title, content, category, pinned, view_count, created_at, created_by, updated_at, updated_by)
WITH RECURSIVE numbers(n) AS (
    SELECT 1 UNION ALL SELECT n + 1 FROM numbers WHERE n < 120
)
SELECT CONCAT('샘플 공지사항 #', n), CONCAT('샘플 공지 본문 ', n),
       ELT(1 + MOD(n, 3), 'GENERAL', 'SYSTEM', 'EVENT'), n <= 3, MOD(n * 37, 500),
       DATE_SUB(NOW(), INTERVAL (IF(n > 100, 730, 0) + n) DAY), 'system', NOW(), 'system'
FROM numbers WHERE NOT EXISTS (SELECT 1 FROM notice);
-- <<< sample
