MERGE INTO users u USING (
    SELECT 'admin' AS login_id, '{bcrypt}$2b$10$WXPBoKIGAxke5tPiMhIJGu1lSceXk5AlGakjidQFOmysS.Hno1AhS' AS password, '관리자' AS name, 'admin@example.com' AS email, 'ADMIN' AS role FROM dual
    UNION ALL
    SELECT 'user',  '{bcrypt}$2b$10$cA4le39NlusCmdS6MWJF9OzBIF242Pol4gcwovLnx/x/jYcT4TkGK', '홍길동', 'user@example.com',  'USER' FROM dual
) s ON (u.login_id = s.login_id)
WHEN NOT MATCHED THEN INSERT (login_id, password, name, email, role)
VALUES (s.login_id, s.password, s.name, s.email, s.role);

-- >>> sample
INSERT INTO notice(title, content, category, pinned, view_count, created_at, created_by, updated_at, updated_by)
SELECT '샘플 공지사항 #' || n, '샘플 공지 본문 ' || n,
       CASE MOD(n, 3) WHEN 0 THEN 'GENERAL' WHEN 1 THEN 'SYSTEM' ELSE 'EVENT' END,
       n <= 3, MOD(n * 37, 500), CURRENT_TIMESTAMP - NUMTODSINTERVAL(n + CASE WHEN n > 100 THEN 730 ELSE 0 END, 'DAY'),
       'system', CURRENT_TIMESTAMP, 'system'
FROM (SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 120)
WHERE NOT EXISTS (SELECT 1 FROM notice);
-- <<< sample
