import { http } from '@/shared/api/client'
import { ACCESS_REASON_HEADER } from './accessReason'

export interface DownloadOptions {
  /** 개인정보 다운로드 사유 - X-Access-Reason 헤더로 보낸다 (헤더는 ASCII 만 안전하므로 encodeURIComponent) */
  reason?: string
}

/**
 * 파일 다운로드 (엑셀 등). 인증 헤더가 필요하므로 <a href> 대신 axios(blob) 로 받는다.
 * 파일명은 서버 Content-Disposition(filename*=UTF-8'') 을 우선 사용.
 */
export async function downloadFile(
  url: string,
  params?: Record<string, unknown>,
  fallbackName = 'download',
  options: DownloadOptions = {},
) {
  const headers = options.reason ? { [ACCESS_REASON_HEADER]: encodeURIComponent(options.reason) } : undefined
  const res = await http.get<Blob>(url, { params, headers, responseType: 'blob', timeout: 300_000 })
  const filename = parseFilename(res.headers['content-disposition']) ?? fallbackName

  const blobUrl = URL.createObjectURL(res.data)
  const a = document.createElement('a')
  a.href = blobUrl
  a.download = filename
  document.body.appendChild(a)
  a.click()
  a.remove()
  URL.revokeObjectURL(blobUrl)
}

function parseFilename(disposition?: string): string | null {
  if (!disposition) return null
  const utf8 = /filename\*=UTF-8''([^;]+)/i.exec(disposition)
  if (utf8) return decodeURIComponent(utf8[1])
  const plain = /filename="?([^";]+)"?/i.exec(disposition)
  return plain ? plain[1] : null
}
