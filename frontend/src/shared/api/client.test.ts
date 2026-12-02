import { AxiosError, AxiosHeaders } from 'axios'
import { describe, expect, it } from 'vitest'
import { toApiError } from './client'
import { ApiError } from './types'

function axiosError(status: number, data: unknown) {
  const headers = new AxiosHeaders({ 'x-trace-id': 'hdr-trace' })
  return new AxiosError('fail', 'ERR', undefined, undefined, {
    status,
    statusText: '',
    data,
    headers,
    config: { headers },
  })
}

describe('toApiError', () => {
  it('maps backend ApiResponse error body', () => {
    const e = toApiError(
      axiosError(400, {
        success: false,
        error: { code: 'C001', message: '입력값이 올바르지 않습니다.', fieldErrors: [{ field: 'title', reason: '필수' }] },
        traceId: 'abc123',
      }),
    )
    expect(e).toBeInstanceOf(ApiError)
    expect(e.code).toBe('C001')
    expect(e.status).toBe(400)
    expect(e.traceId).toBe('abc123')
    expect(e.fieldErrors[0].field).toBe('title')
    expect(e.displayMessage).toContain('abc123')
  })

  it('falls back to HTTP status when body is not ApiResponse', () => {
    const e = toApiError(axiosError(502, '<html>Bad Gateway</html>'))
    expect(e.code).toBe('HTTP_502')
    expect(e.traceId).toBe('hdr-trace')
  })
})
