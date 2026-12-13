import { useId, useRef, useState, type ChangeEvent, type DragEvent } from 'react'
import { FileText, Upload, X } from 'lucide-react'
import { Button } from '@/shared/ui/button'
import { API } from '@/shared/api/endpoints'
import { errorMessage } from '@/shared/lib/form'
import { formatFileSize } from '@/shared/lib/format'
import {
  DEFAULT_ALLOWED_EXTENSIONS,
  DEFAULT_MAX_FILE_SIZE,
  uploadFile,
  validateUploadFile,
  type UploadedFile,
} from '@/shared/lib/upload'
import { cn } from '@/shared/lib/utils'

interface Props {
  value: UploadedFile[]
  onChange: (files: UploadedFile[]) => void
  multiple?: boolean
  maxFiles?: number
  allowedExtensions?: readonly string[]
  maxSizeBytes?: number
  uploadUrl?: string
  disabled?: boolean
  className?: string
}

/**
 * 공통 파일 업로드 필드 (드래그&드롭 · 확장자/용량 사전 검증 · 진행률 표시 · 백엔드 /api/files 연동).
 * 업로드된 첨부는 서버에 TEMP 상태로 저장되며, 폼 저장 시 업무 API 에서 confirm 처리한다.
 */
export function FileUploadField({
  value,
  onChange,
  multiple = false,
  maxFiles = multiple ? 10 : 1,
  allowedExtensions = DEFAULT_ALLOWED_EXTENSIONS,
  maxSizeBytes = DEFAULT_MAX_FILE_SIZE,
  uploadUrl = API.files.upload,
  disabled = false,
  className,
}: Props) {
  const inputId = useId()
  const inputRef = useRef<HTMLInputElement>(null)
  const [dragging, setDragging] = useState(false)
  const [uploading, setUploading] = useState(false)
  const [progress, setProgress] = useState(0)
  const [error, setError] = useState<string | null>(null)

  const accept = allowedExtensions.map((e) => (e.startsWith('.') ? e : `.${e}`)).join(',')

  const handleFiles = async (fileList: FileList | null) => {
    if (!fileList || fileList.length === 0 || disabled) return
    setError(null)
    const selected = Array.from(fileList)
    const nextLimit = multiple ? maxFiles - value.length : 1
    if (nextLimit <= 0) {
      setError(`최대 ${maxFiles}개까지 첨부할 수 있습니다.`)
      return
    }
    const targets = selected.slice(0, nextLimit)
    for (const f of targets) {
      const validationError = validateUploadFile(f, { allowedExtensions, maxSizeBytes })
      if (validationError) {
        setError(`${f.name}: ${validationError}`)
        return
      }
    }

    setUploading(true)
    setProgress(0)
    const uploaded: UploadedFile[] = []
    try {
      for (let i = 0; i < targets.length; i++) {
        const saved = await uploadFile(targets[i], {
          url: uploadUrl,
          onProgress: (pct) => setProgress(Math.round(((i + pct / 100) / targets.length) * 100)),
        })
        uploaded.push(saved)
      }
      onChange(multiple ? [...value, ...uploaded] : uploaded)
    } catch (e) {
      setError(errorMessage(e, '파일 업로드에 실패했습니다.'))
    } finally {
      setUploading(false)
      setProgress(0)
      if (inputRef.current) inputRef.current.value = ''
    }
  }

  const onInputChange = (e: ChangeEvent<HTMLInputElement>) => {
    void handleFiles(e.target.files)
  }

  const onDrop = (e: DragEvent<HTMLDivElement>) => {
    e.preventDefault()
    setDragging(false)
    void handleFiles(e.dataTransfer.files)
  }

  const remove = (id: number) => {
    onChange(value.filter((f) => f.id !== id))
  }

  return (
    <div className={cn('space-y-2', className)}>
      <div
        onDragOver={(e) => {
          e.preventDefault()
          if (!disabled) setDragging(true)
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={onDrop}
        className={cn(
          'flex flex-col items-center justify-center gap-2 rounded-md border border-dashed px-4 py-5 text-center transition-colors',
          dragging ? 'border-primary bg-primary/5' : 'border-input bg-muted/20',
          disabled && 'pointer-events-none opacity-60',
        )}
      >
        <input
          ref={inputRef}
          id={inputId}
          type="file"
          multiple={multiple}
          accept={accept}
          disabled={disabled || uploading}
          onChange={onInputChange}
          className="sr-only"
          aria-label="파일 선택"
        />
        <Upload className="size-5 text-muted-foreground" aria-hidden="true" />
        <div className="text-xs text-muted-foreground">
          파일을 끌어다 놓거나{' '}
          <Button
            type="button"
            variant="link"
            size="sm"
            className="h-auto p-0 text-xs"
            disabled={disabled || uploading}
            onClick={() => inputRef.current?.click()}
          >
            파일 선택
          </Button>
          을 클릭하세요 (최대 {formatFileSize(maxSizeBytes)})
        </div>
        {uploading && (
          <div className="w-full max-w-xs space-y-1">
            <div className="h-1.5 w-full overflow-hidden rounded-full bg-muted">
              <div className="h-full bg-primary transition-all" style={{ width: `${progress}%` }} />
            </div>
            <p className="text-xs text-muted-foreground">업로드 중... {progress}%</p>
          </div>
        )}
      </div>

      {error && (
        <p role="alert" className="text-xs text-destructive">
          {error}
        </p>
      )}

      {value.length > 0 && (
        <ul className="divide-y rounded-md border bg-background text-sm">
          {value.map((file) => (
            <li key={file.id} className="flex items-center justify-between gap-2 px-3 py-2">
              <span className="flex min-w-0 items-center gap-2">
                <FileText className="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                <span className="truncate">{file.originalName}</span>
                <span className="shrink-0 text-xs text-muted-foreground">{formatFileSize(file.sizeBytes)}</span>
              </span>
              <Button
                type="button"
                variant="ghost"
                size="icon"
                className="size-7 shrink-0"
                disabled={disabled}
                aria-label={`${file.originalName} 삭제`}
                onClick={() => remove(file.id)}
              >
                <X className="size-3.5" />
              </Button>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
