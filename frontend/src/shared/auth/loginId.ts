/** 계정 아이디 형식 - 백엔드 User.LOGIN_ID_REGEX / LOGIN_ID_MESSAGE 와 같은 값 (로그인·사용자 등록이 같이 쓴다) */
export const LOGIN_ID_PATTERN = /^[A-Za-z0-9._-]{3,50}$/
export const LOGIN_ID_MESSAGE = '아이디는 영문·숫자·._- 3~50자입니다.'
