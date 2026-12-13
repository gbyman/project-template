import { ChevronLeft, ChevronRight, ChevronsLeft, ChevronsRight } from 'lucide-react'
import { Button } from '@/shared/ui/button'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/shared/ui/select'
import { formatNumber } from '@/shared/lib/format'
import { PAGE_SIZE_OPTIONS } from './pageSize'

interface Props {
  pageIndex: number
  pageSize: number
  pageCount: number
  totalElements: number
  onPageChange: (pageIndex: number) => void
  onPageSizeChange?: (pageSize: number) => void
  pageSizeOptions?: readonly number[]
}

/** 한국 SI 화면에서 익숙한 "번호 페이지" 방식 (최대 10개 페이지 번호 노출) */
export function DataTablePagination({
  pageIndex,
  pageSize,
  pageCount,
  totalElements,
  onPageChange,
  onPageSizeChange,
  pageSizeOptions = PAGE_SIZE_OPTIONS,
}: Props) {
  const blockSize = 10
  const blockStart = Math.floor(pageIndex / blockSize) * blockSize
  const pages = Array.from({ length: Math.min(blockSize, pageCount - blockStart) }, (_, i) => blockStart + i)

  return (
    <div className="flex flex-wrap items-center justify-between gap-3 text-sm">
      <div className="text-muted-foreground">
        총 <span className="font-medium text-foreground">{formatNumber(totalElements)}</span>건
      </div>

      <div className="flex items-center gap-1">
        <Button variant="ghost" size="icon" onClick={() => onPageChange(0)} disabled={pageIndex === 0} aria-label="첫 페이지">
          <ChevronsLeft />
        </Button>
        <Button
          variant="ghost"
          size="icon"
          onClick={() => onPageChange(pageIndex - 1)}
          disabled={pageIndex === 0}
          aria-label="이전 페이지"
        >
          <ChevronLeft />
        </Button>
        {pages.map((p) => (
          <Button
            key={p}
            size="sm"
            variant={p === pageIndex ? 'default' : 'ghost'}
            className="min-w-8"
            aria-label={`${p + 1}페이지`}
            aria-current={p === pageIndex ? 'page' : undefined}
            onClick={() => onPageChange(p)}
          >
            {p + 1}
          </Button>
        ))}
        <Button
          variant="ghost"
          size="icon"
          onClick={() => onPageChange(pageIndex + 1)}
          disabled={pageIndex >= pageCount - 1}
          aria-label="다음 페이지"
        >
          <ChevronRight />
        </Button>
        <Button
          variant="ghost"
          size="icon"
          onClick={() => onPageChange(pageCount - 1)}
          disabled={pageIndex >= pageCount - 1}
          aria-label="마지막 페이지"
        >
          <ChevronsRight />
        </Button>
      </div>

      {onPageSizeChange ? (
        <Select value={String(pageSize)} onValueChange={(v) => onPageSizeChange(Number(v))}>
          <SelectTrigger className="w-28" aria-label="페이지당 행 수">
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            {pageSizeOptions.map((s) => (
              <SelectItem key={s} value={String(s)}>
                {s}개씩
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      ) : (
        <div />
      )}
    </div>
  )
}
