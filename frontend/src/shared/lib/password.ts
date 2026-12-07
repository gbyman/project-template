import { z } from 'zod'

/*
 * 비밀번호 규칙 - 백엔드 PasswordPolicy(@Password) 와 값·문구가 같아야 한다 (바꿀 때 두 곳을 같이).
 * 10자 이상 72바이트(UTF-8, bcrypt 한도) 이하, 영문·숫자·특수문자 중 2종류 이상, 아이디와 같으면 안 됨 (아이디 비교는 폼에서)
 */
/** 화면 안내용 규칙 요약 */
export const PASSWORD_RULE = '10~72자(한글은 1자를 3자로 계산), 영문·숫자·특수문자 중 2종류 이상'
export const PASSWORD_RULE_MESSAGE = `비밀번호는 ${PASSWORD_RULE}이어야 합니다.`
export const PASSWORD_SAME_AS_LOGIN_ID_MESSAGE = '비밀번호는 아이디와 같을 수 없습니다.'
export const PASSWORD_SAME_AS_CURRENT_MESSAGE = '새 비밀번호가 현재 비밀번호와 같습니다.'

/** bcrypt 입력 한도 (UTF-8 바이트) */
const MAX_BYTES = 72

/** 영문 · 숫자 · 특수문자(영문·숫자·공백이 아닌 문자, 공백은 길이에만 포함) */
const KINDS = [/[A-Za-z]/, /[0-9]/, /[^A-Za-z0-9\s]/]

export const passwordSchema = z
  .string()
  .min(10, PASSWORD_RULE_MESSAGE)
  .refine((pw) => new TextEncoder().encode(pw).length <= MAX_BYTES, PASSWORD_RULE_MESSAGE)
  .refine((pw) => KINDS.filter((kind) => kind.test(pw)).length >= 2, PASSWORD_RULE_MESSAGE)
