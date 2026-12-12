import {
  flexRender,
  getCoreRowModel,
  useReactTable,
  type ColumnDef,
  type SortingState,
} from '@tanstack/react-table'
import { useEffect } from 'react'
import { ArrowDown, ArrowUp, ArrowUpDown } from 'lucide-react'
import { QueryError } from '@/shared/components/QueryError'
import { Skeleton } from '@/shared/ui/skeleton'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/shared/ui/table'
import { cn } from '@/shared/lib/utils'
import { DataTablePagination } from './DataTablePagination'

/**
 * 공통 DataTable (TanStack Table + 서버 페이징/정렬).
 *
 * - 페이징/정렬 상태는 부모가 소유 (URL query 나 검색 폼과 함께 관리하기 쉽도록 controlled)
 * - 컬럼 정의에 `meta.className` 으로 셀 정렬/너비 지정
 * - 다른 그리드(AG Grid, 상용 그리드)로 바꿀 때 이 컴포넌트의 props 계약만 유지하면 화면 코드는 그대로
 *
 * @example
 * <DataTable columns={columns} data={page?.content ?? []} totalElements={page?.totalElements ?? 0}
 *   pageIndex={params.page} pageSize={params.size} sorting={sorting}
 *   onPageChange={...} onPageSizeChange={...} onSortingChange={...} loading={isFetching} />
 */
declare module '@tanstack/react-table' {
  // eslint-disable-next-line @typescript-eslint/no-unused-vars
  interface ColumnMeta<TData, TValue> {
    className?: string
    headerClassName?: string
  }
}

export interface DataTableProps<TData> {
  columns: ColumnDef<TData, unknown>[]
  data: TData[]
  totalElements: number
  pageIndex: number
  pageSize: number
  onPageChange: (pageIndex: number) => void
  onPageSizeChange?: (pageSize: number) => void
  sorting?: SortingState
  onSortingChange?: (sorting: SortingState) => void
  loading?: boolean
  /** 조회 실패 (useQuery 의 error) - 있으면 빈 목록 문구 대신 오류를 보인다 */
  error?: unknown
  emptyMessage?: string
  onRowClick?: (row: TData) => void
  getRowId?: (row: TData) => string
}

export function DataTable<TData>({
  columns,
  data,
  totalElements,
  pageIndex,
  pageSize,
  onPageChange,
  onPageSizeChange,
  sorting = [],
  onSortingChange,
  loading,
  error,
  emptyMessage = '조회된 데이터가 없습니다.',
  onRowClick,
  getRowId,
}: DataTableProps<TData>) {
  const pageCount = Math.max(1, Math.ceil(totalElements / pageSize))

  // 지금 페이지가 없어졌으면(마지막 페이지의 마지막 행 삭제·URL 의 큰 page) 마지막 페이지로 간다
  const pageOutOfRange = !loading && !error && totalElements > 0 && pageIndex >= pageCount
  useEffect(() => {
    if (pageOutOfRange) onPageChange(pageCount - 1)
  }, [pageOutOfRange, pageCount, onPageChange])

  // eslint-disable-next-line react-hooks/incompatible-library -- TanStack Table 은 React Compiler 메모이제이션 대상 아님
  const table = useReactTable({
    data,
    columns,
    getRowId,
    pageCount,
    state: { sorting, pagination: { pageIndex, pageSize } },
    manualPagination: true,
    manualSorting: true,
    enableMultiSort: false,
    // 서버 정렬은 항상 한 컬럼 - 정렬 해제 단계를 두면 기본 정렬 컬럼(DESC)이 ASC 로 바뀌지 않는다 (asc ↔ desc 만 오간다)
    enableSortingRemoval: false,
    onSortingChange: (updater) => {
      const next = typeof updater === 'function' ? updater(sorting) : updater
      onSortingChange?.(next)
    },
    getCoreRowModel: getCoreRowModel(),
  })

  const showSkeleton = loading && data.length === 0

  return (
    <div className="flex flex-col gap-3">
      <div className="rounded-lg border bg-card">
        <Table>
          <TableHeader>
            {table.getHeaderGroups().map((hg) => (
              <TableRow key={hg.id} className="hover:bg-transparent">
                {hg.headers.map((header) => {
                  const canSort = header.column.getCanSort() && !!onSortingChange
                  const sorted = header.column.getIsSorted()
                  return (
                    <TableHead key={header.id} className={header.column.columnDef.meta?.headerClassName}>
                      {header.isPlaceholder ? null : canSort ? (
                        <button
                          type="button"
                          className="inline-flex items-center gap-1 hover:text-foreground"
                          onClick={header.column.getToggleSortingHandler()}
                        >
                          {flexRender(header.column.columnDef.header, header.getContext())}
                          {sorted === 'asc' ? (
                            <ArrowUp className="size-3.5" />
                          ) : sorted === 'desc' ? (
                            <ArrowDown className="size-3.5" />
                          ) : (
                            <ArrowUpDown className="size-3.5 opacity-40" />
                          )}
                        </button>
                      ) : (
                        flexRender(header.column.columnDef.header, header.getContext())
                      )}
                    </TableHead>
                  )
                })}
              </TableRow>
            ))}
          </TableHeader>
          <TableBody className={cn(loading && data.length > 0 && 'opacity-60 transition-opacity')}>
            {showSkeleton ? (
              Array.from({ length: Math.min(pageSize, 8) }).map((_, i) => (
                <TableRow key={`sk-${i}`}>
                  {columns.map((_c, j) => (
                    <TableCell key={j}>
                      <Skeleton className="h-4 w-full" />
                    </TableCell>
                  ))}
                </TableRow>
              ))
            ) : table.getRowModel().rows.length === 0 ? (
              <TableRow className="hover:bg-transparent">
                <TableCell colSpan={columns.length} className="h-32 text-center text-muted-foreground">
                  {error ? <QueryError error={error} fallback="목록을 불러오지 못했습니다." /> : emptyMessage}
                </TableCell>
              </TableRow>
            ) : (
              table.getRowModel().rows.map((row) => (
                <TableRow
                  key={row.id}
                  className={cn(onRowClick && 'cursor-pointer')}
                  onClick={onRowClick ? () => onRowClick(row.original) : undefined}
                  // 클릭할 수 있는 행은 키보드로도 연다 (Tab 으로 이동, Enter·Space)
                  tabIndex={onRowClick ? 0 : undefined}
                  onKeyDown={
                    onRowClick
                      ? (e) => {
                          if (e.target === e.currentTarget && (e.key === 'Enter' || e.key === ' ')) {
                            e.preventDefault()
                            onRowClick(row.original)
                          }
                        }
                      : undefined
                  }
                >
                  {row.getVisibleCells().map((cell) => (
                    <TableCell key={cell.id} className={cell.column.columnDef.meta?.className}>
                      {flexRender(cell.column.columnDef.cell, cell.getContext())}
                    </TableCell>
                  ))}
                </TableRow>
              ))
            )}
          </TableBody>
        </Table>
      </div>
      <DataTablePagination
        pageIndex={pageIndex}
        pageSize={pageSize}
        pageCount={pageCount}
        totalElements={totalElements}
        onPageChange={onPageChange}
        onPageSizeChange={onPageSizeChange}
      />
    </div>
  )
}
