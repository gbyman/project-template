import { HttpResponse } from 'msw'
import { setupServer } from 'msw/node'
import type { FieldErrorDetail } from '@/shared/api/types'

/**
 * 테스트용 가짜 API 서버 (MSW).
 * axios 를 mock 하지 않고 네트워크 단에서 가로채므로 인터셉터·에러 변환까지 실제 코드 그대로 검증된다.
 *
 * 사용법: 각 테스트에서 필요한 응답만 등록 (afterEach 에서 자동 초기화)
 *   server.use(http.get('/api/notices', () => ok(page)))
 */
export const server = setupServer()

/** 백엔드 ApiResponse 성공 바디 */
export function ok<T>(data: T, init?: ResponseInit) {
  return HttpResponse.json({ success: true, data, traceId: 'test-trace', timestamp: '2026-01-01T00:00:00' }, init)
}

/** 백엔드 ApiResponse 실패 바디 (BusinessException → GlobalExceptionHandler 형식) */
export function fail(status: number, code: string, message: string, fieldErrors?: FieldErrorDetail[]) {
  return HttpResponse.json(
    {
      success: false,
      error: { code, message, fieldErrors },
      traceId: 'err-trace',
      timestamp: '2026-01-01T00:00:00',
    },
    { status },
  )
}
