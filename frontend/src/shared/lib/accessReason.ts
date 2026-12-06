import { z } from 'zod'

/** 개인정보 다운로드 사유 - 백엔드 AccessReason 과 같은 규칙·문구 */
export const ACCESS_REASON_HEADER = 'X-Access-Reason'
export const ACCESS_REASON_MAX = 500
export const ACCESS_REASON_REQUIRED_MESSAGE = '개인정보 다운로드 사유를 입력하세요.'
export const ACCESS_REASON_TOO_LONG_MESSAGE = `사유는 ${ACCESS_REASON_MAX}자 이하여야 합니다.`

export const accessReasonSchema = z
  .string()
  .trim()
  .min(1, ACCESS_REASON_REQUIRED_MESSAGE)
  .max(ACCESS_REASON_MAX, ACCESS_REASON_TOO_LONG_MESSAGE)
