import { http, HttpResponse } from 'msw'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { server } from '@/test/server'
import { downloadFile } from './download'

describe('downloadFile', () => {
  let clicked: { href: string; download: string }[]

  beforeEach(() => {
    clicked = []
    // jsdom 에는 object URL API 가 없다
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: vi.fn(() => 'blob:mock'), revokeObjectURL: vi.fn() }))
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      clicked.push({ href: this.href, download: this.download })
    })
  })

  afterEach(() => {
    expect(document.querySelectorAll('a')).toHaveLength(0) // 임시 <a> 정리 확인
  })

  const respondWith = (disposition?: string) =>
    server.use(
      http.get('/api/files/report', () =>
        HttpResponse.arrayBuffer(new ArrayBuffer(4), {
          headers: disposition ? { 'Content-Disposition': disposition } : {},
        }),
      ),
    )

  it('keeps the blob URL alive until the browser has started the download', async () => {
    // Safari 등은 click() 뒤 다운로드를 비동기로 시작한다 - 바로 해제하면 실패하거나 빈 파일이 된다
    respondWith('attachment; filename="report.xlsx"')
    await downloadFile('/api/files/report')
    expect(URL.revokeObjectURL).not.toHaveBeenCalled()
    await vi.waitFor(() => expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:mock'), { timeout: 3000 })
  })

  it('uses UTF-8 filename* from Content-Disposition (Korean file names)', async () => {
    respondWith(`attachment; filename="report.xlsx"; filename*=UTF-8''${encodeURIComponent('공지사항_목록.xlsx')}`)
    await downloadFile('/api/files/report')
    expect(clicked).toEqual([{ href: 'blob:mock', download: '공지사항_목록.xlsx' }])
  })

  it('falls back to the plain filename when filename* is malformed', async () => {
    respondWith(`attachment; filename="report.xlsx"; filename*=UTF-8''bad%E0%A4%A`)
    await downloadFile('/api/files/report')
    expect(clicked).toEqual([{ href: 'blob:mock', download: 'report.xlsx' }])
  })

  it('falls back to plain filename', async () => {
    respondWith('attachment; filename="plain.csv"')
    await downloadFile('/api/files/report')
    expect(clicked[0].download).toBe('plain.csv')
  })

  it('uses the fallback name when header is missing', async () => {
    respondWith()
    await downloadFile('/api/files/report', undefined, 'report.xlsx')
    expect(clicked[0].download).toBe('report.xlsx')
  })

  it('sends search params', async () => {
    let query = ''
    server.use(
      http.get('/api/files/report', ({ request }) => {
        query = new URL(request.url).search
        return HttpResponse.arrayBuffer(new ArrayBuffer(1))
      }),
    )
    await downloadFile('/api/files/report', { keyword: '점검' })
    expect(new URLSearchParams(query).get('keyword')).toBe('점검')
  })

  it('sends the access reason header encoded', async () => {
    let header: string | null = null
    server.use(
      http.get('/api/files/report', ({ request }) => {
        header = request.headers.get('x-access-reason')
        return HttpResponse.arrayBuffer(new ArrayBuffer(1))
      }),
    )
    await downloadFile('/api/files/report', undefined, 'x', { reason: '월간 점검' })
    expect(header).toBe(encodeURIComponent('월간 점검'))
  })

  it('sends no reason header by default', async () => {
    let header: string | null = 'unset'
    server.use(
      http.get('/api/files/report', ({ request }) => {
        header = request.headers.get('x-access-reason')
        return HttpResponse.arrayBuffer(new ArrayBuffer(1))
      }),
    )
    await downloadFile('/api/files/report')
    expect(header).toBeNull()
  })
})
