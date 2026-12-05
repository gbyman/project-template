-- 관리자가 등록·초기화한 비밀번호는 첫 로그인 때 변경을 강제한다 (access token claim pwc)
-- 기존 사용자·시드·최초 관리자 명령으로 만든 관리자는 false
ALTER TABLE users ADD COLUMN password_change_required BOOLEAN NOT NULL DEFAULT FALSE;
