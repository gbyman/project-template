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
  // Safari 등은 click() 뒤 다운로드를 비동기로 시작한다 - 바로 해제하면 실패하거나 빈 파일이 된다
  setTimeout(() => URL.revokeObjectURL(blobUrl), REVOKE_DELAY_MS)
}

const REVOKE_DELAY_MS = 1_000

function parseFilename(disposition?: string): string | null {
  if (!disposition) return null
  const utf8 = /filename\*=UTF-8''([^;]+)/i.exec(disposition)
  if (utf8) {
    try {
      return decodeURIComponent(utf8[1])
    } catch {
      /* 잘못 인코딩된 filename* → 아래 filename 으로 (이미 받은 파일을 버리지 않는다) */
    }
  }
  const plain = /filename="?([^";]+)"?/i.exec(disposition)
  return plain ? plain[1] : null
}
