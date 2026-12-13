-- 아이디는 대소문자만 다른 값(Admin / admin)을 함께 쓸 수 없다. 로그인 조회는 지금처럼 정확히 일치해야 한다.
-- 이미 대소문자만 다른 아이디가 있으면 이 인덱스 생성이 실패한다 - 먼저 정리할 것.
CREATE UNIQUE INDEX uk_users_login_id_lower ON users (LOWER(login_id));
