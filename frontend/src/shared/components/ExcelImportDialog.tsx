import { useRef, useState, type ChangeEvent } from 'react'
import { Download, FileSpreadsheet, Upload } from 'lucide-react'
import { Button } from '@/shared/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/shared/ui/dialog'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/shared/ui/table'
import { errorMessage } from '@/shared/lib/form'
import { formatFileSize } from '@/shared/lib/format'
import { DEFAULT_MAX_FILE_SIZE, validateUploadFile } from '@/shared/lib/upload'

/** 백엔드 ExcelImporter.RowError 와 같은 모양 (1-based 엑셀 행 번호) */
export interface ExcelRowError {
  rowNumber: number
  column: string
  message: string
}

export interface ExcelImportSummary {
  importedCount: number
  errors: ExcelRowError[]
}

const EXCEL_EXTENSIONS = ['xlsx', 'xls'] as const

interface Props {
  open: boolean
  onOpenChange: (open: boolean) => void
  title?: string
  description?: string
  maxSizeBytes?: number
  onDownloadTemplate?: () => Promise<void> | void
  onImport: (file: File, onProgress: (percent: number) => void) => Promise<ExcelImportSummary>
}

/**
 * 엑셀 일괄 업로드 공용 다이얼로그 (백엔드 ExcelImporter 와 짝).
 * 양식 다운로드 · 파일 선택 · 진행률 · 행별 오류 테이블(행 번호/컬럼/사유) 표시를 제공한다.
 */
export function ExcelImportDialog({
  open,
  onOpenChange,
  title = '엑셀 일괄 업로드',
  description = '양식에 맞춰 작성한 .xlsx 또는 .xls 파일을 선택하세요.',
  maxSizeBytes = DEFAULT_MAX_FILE_SIZE,
  onDownloadTemplate,
  onImport,
}: Props) {
  const inputRef = useRef<HTMLInputElement>(null)
  const [file, setFile] = useState<File | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [progress, setProgress] = useState(0)
  const [error, setError] = useState<string | null>(null)
  const [result, setResult] = useState<ExcelImportSummary | null>(null)

  const reset = () => {
    setFile(null)
    setError(null)
    setResult(null)
    setProgress(0)
    if (inputRef.current) inputRef.current.value = ''
  }

  const handleOpenChange = (next: boolean) => {
    if (!next && submitting) return // 가져오는 중에는 닫지 않는다 - 늦게 온 결과가 다시 연 화면에 섞인다
    if (!next) reset()
    onOpenChange(next)
  }

  const onFileChange = (e: ChangeEvent<HTMLInputElement>) => {
    setError(null)
    setResult(null)
    const selected = e.target.files?.[0] ?? null
    if (!selected) {
      setFile(null)
      return
    }
    const validationError = validateUploadFile(selected, { allowedExtensions: EXCEL_EXTENSIONS, maxSizeBytes })
    if (validationError) {
      setFile(null)
      setError(validationError)
      return
    }
    setFile(selected)
  }

  const onSubmit = async () => {
    if (!file || submitting) return
    setError(null)
    setResult(null)
    setSubmitting(true)
    setProgress(0)
    try {
      const summary = await onImport(file, setProgress)
      setResult(summary)
    } catch (e) {
      setError(errorMessage(e, '엑셀 업로드에 실패했습니다.'))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={handleOpenChange}>
      <DialogContent className="max-w-xl">
        <DialogHeader>
          <DialogTitle>{title}</DialogTitle>
          <DialogDescription>{description}</DialogDescription>
        </DialogHeader>

        <div className="space-y-3">
          <div className="flex flex-wrap items-center gap-2">
            <input
              ref={inputRef}
              type="file"
              accept=".xlsx,.xls"
              disabled={submitting}
              onChange={onFileChange}
              className="sr-only"
              aria-label="엑셀 파일 선택"
            />
            <Button type="button" variant="outline" size="sm" disabled={submitting} onClick={() => inputRef.current?.click()}>
              <Upload /> 파일 선택
            </Button>
            {onDownloadTemplate && (
              <Button type="button" variant="ghost" size="sm" disabled={submitting} onClick={() => void onDownloadTemplate()}>
                <Download /> 양식 다운로드
              </Button>
            )}
          </div>

          {file && (
            <div className="flex items-center gap-2 rounded-md border bg-muted/30 px-3 py-2 text-sm">
              <FileSpreadsheet className="size-4 shrink-0 text-primary" aria-hidden="true" />
              <span className="truncate">{file.name}</span>
              <span className="shrink-0 text-xs text-muted-foreground">{formatFileSize(file.size)}</span>
            </div>
          )}

          {submitting && (
            <div className="space-y-1">
              <div className="h-1.5 w-full overflow-hidden rounded-full bg-muted">
                <div className="h-full bg-primary transition-all" style={{ width: `${progress}%` }} />
              </div>
              <p className="text-xs text-muted-foreground">처리 중... {progress}%</p>
            </div>
          )}

          {error && (
            <p role="alert" className="text-sm text-destructive">
              {error}
            </p>
          )}

          {result && result.errors.length === 0 && (
            <p className="rounded-md border border-primary/30 bg-primary/5 px-3 py-2 text-sm">
              {result.importedCount}건의 데이터를 정상적으로 업로드했습니다.
            </p>
          )}

          {result && result.errors.length > 0 && (
            <div className="space-y-2">
              <p className="text-sm font-medium text-destructive">
                오류 {result.errors.length}건이 발견되었습니다. 수정 후 다시 업로드해 주세요.
              </p>
              <div className="max-h-60 overflow-auto rounded-md border">
                <Table>
                  <TableHeader>
                    <TableRow>
                      <TableHead className="w-16">행</TableHead>
                      <TableHead className="w-28">컬럼</TableHead>
                      <TableHead>오류 사유</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {result.errors.map((err, idx) => (
                      <TableRow key={`${err.rowNumber}-${err.column}-${idx}`}>
                        <TableCell className="tabular-nums">{err.rowNumber}</TableCell>
                        <TableCell>{err.column || '-'}</TableCell>
                        <TableCell className="text-destructive">{err.message}</TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </div>
            </div>
          )}
        </div>

        <DialogFooter>
          <Button type="button" variant="outline" disabled={submitting} onClick={() => handleOpenChange(false)}>
            닫기
          </Button>
          <Button type="button" disabled={!file || submitting} loading={submitting} onClick={onSubmit}>
            업로드
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
