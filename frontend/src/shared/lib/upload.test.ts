import { http } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { ok, server } from '@/test/server'
import { uploadFile, validateUploadFile } from './upload'

describe('validateUploadFile', () => {
  it('accepts valid file with allowed extension and size', () => {
    const file = new File(['hello'], 'report.PDF', { type: 'application/pdf' })
    expect(validateUploadFile(file)).toBeNull()
  })

  it('rejects empty files', () => {
    const file = new File([], 'empty.pdf')
    expect(validateUploadFile(file)).toContain('빈 파일')
  })

  it('rejects files exceeding maxSizeBytes', () => {
    const file = new File(['abcdef'], 'big.pdf')
    expect(validateUploadFile(file, { maxSizeBytes: 3 })).toContain('이하만')
  })

  it('rejects disallowed extensions', () => {
    const file = new File(['echo hi'], 'evil.sh')
    expect(validateUploadFile(file, { allowedExtensions: ['pdf', '.png'] })).toContain('허용되지 않는 파일 형식')
  })
})

describe('uploadFile', () => {
  it('posts multipart FormData to /api/files and unwraps ApiResponse', async () => {
    let receivedField: FormDataEntryValue | null = null
    server.use(
      http.post('/api/files', async ({ request }) => {
        const form = await request.formData()
        receivedField = form.get('file')
        return ok({ id: 42, originalName: 'hello.txt', sizeBytes: 5 })
      }),
    )

    const onProgress = vi.fn()
    const file = new File(['hello'], 'hello.txt', { type: 'text/plain' })
    const saved = await uploadFile(file, { onProgress })

    expect(saved).toEqual({ id: 42, originalName: 'hello.txt', sizeBytes: 5 })
    expect(receivedField).toMatchObject({ name: 'hello.txt', size: 5 })
  })
})
