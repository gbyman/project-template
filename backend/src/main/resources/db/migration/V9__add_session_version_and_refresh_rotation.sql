-- 계정 상태가 바뀌면(비밀번호 초기화·사용 중지·역할 변경·본인 비밀번호 변경) 증가 - access token 의 sv claim 과 다르면 거부
ALTER TABLE users ADD COLUMN session_version INTEGER NOT NULL DEFAULT 0;

-- refresh token 회전 시각. 회전한 토큰은 만료(expires_at)까지 남겨 두고, grace 뒤에 다시 쓰이면 재사용(탈취 의심)으로 본다
ALTER TABLE refresh_token ADD COLUMN rotated_at TIMESTAMP;
