import { http } from '@/shared/api/client'
import { API } from '@/shared/api/endpoints'
import type { ApiResponse } from '@/shared/api/types'
import { formatFileSize } from './format'

/** 백엔드 FileController.UploadResponse 와 같은 모양 */
export interface UploadedFile {
  id: number
  originalName: string
  sizeBytes: number
}

/** 백엔드 AppProperties.File 기본 허용 확장자와 동일 */
export const DEFAULT_ALLOWED_EXTENSIONS = [
  'pdf',
  'png',
  'jpg',
  'jpeg',
  'gif',
  'xlsx',
  'xls',
  'docx',
  'pptx',
  'txt',
  'csv',
  'zip',
] as const

/** 백엔드 spring.servlet.multipart.max-file-size(50MB) 와 동일 */
export const DEFAULT_MAX_FILE_SIZE = 50 * 1024 * 1024

export interface UploadValidationOptions {
  allowedExtensions?: readonly string[]
  maxSizeBytes?: number
}

export interface UploadOptions extends UploadValidationOptions {
  url?: string
  fieldName?: string
  onProgress?: (percent: number) => void
  signal?: AbortSignal
}

/** 업로드 전 클라이언트 사전 검증 (서버에서도 확장자·매직 바이트·용량을 다시 검증한다) */
export function validateUploadFile(
  file: File,
  { allowedExtensions = DEFAULT_ALLOWED_EXTENSIONS, maxSizeBytes = DEFAULT_MAX_FILE_SIZE }: UploadValidationOptions = {},
): string | null {
  if (file.size === 0) {
    return '빈 파일은 업로드할 수 없습니다.'
  }
  if (file.size > maxSizeBytes) {
    return `파일 크기는 ${formatFileSize(maxSizeBytes)} 이하만 가능합니다.`
  }
  if (allowedExtensions.length > 0) {
    const ext = file.name.includes('.') ? file.name.split('.').pop()?.toLowerCase() ?? '' : ''
    const allowed = allowedExtensions.map((e) => e.replace(/^\./, '').toLowerCase())
    if (!ext || !allowed.includes(ext)) {
      return `허용되지 않는 파일 형식입니다. (${allowed.join(', ')})`
    }
  }
  return null
}

/** 공통 파일 업로드 헬퍼 (백엔드 POST /api/files, 진행률·취소·401 refresh 지원) */
export async function uploadFile<T = UploadedFile>(
  file: File,
  { url = API.files.upload, fieldName = 'file', onProgress, signal }: UploadOptions = {},
): Promise<T> {
  const formData = new FormData()
  formData.append(fieldName, file)
  const res = await http.post<ApiResponse<T>>(url, formData, {
    timeout: 300_000,
    signal,
    onUploadProgress: onProgress
      ? (event) => {
          if (event.total && event.total > 0) {
            onProgress(Math.min(100, Math.round((event.loaded * 100) / event.total)))
          }
        }
      : undefined,
  })
  return res.data.data as T
}
