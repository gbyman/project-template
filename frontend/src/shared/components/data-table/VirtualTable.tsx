import { useRef } from 'react'
import { flexRender, getCoreRowModel, getSortedRowModel, useReactTable, type ColumnDef } from '@tanstack/react-table'
import { useVirtualizer } from '@tanstack/react-virtual'
import { cn } from '@/shared/lib/utils'

/**
 * 대용량 클라이언트 그리드 (수천~수만 행을 한 번에 받아 스크롤로 보여줄 때).
 * 화면에 보이는 행만 DOM 에 그린다 (TanStack Virtual). 정렬은 클라이언트에서.
 *
 * 서버 페이징이 가능한 목록은 DataTable 을 쓰고, 이건 "전체를 한 화면에서 훑어봐야 하는" 경우에만 사용.
 */
interface VirtualTableProps<TData> {
  columns: ColumnDef<TData, unknown>[]
  data: TData[]
  height?: number
  rowHeight?: number
}

export function VirtualTable<TData>({ columns, data, height = 560, rowHeight = 40 }: VirtualTableProps<TData>) {
  const parentRef = useRef<HTMLDivElement>(null)

  // eslint-disable-next-line react-hooks/incompatible-library -- TanStack Table/Virtual 은 React Compiler 메모이제이션 대상 아님
  const table = useReactTable({
    data,
    columns,
    getCoreRowModel: getCoreRowModel(),
    getSortedRowModel: getSortedRowModel(),
  })
  const rows = table.getRowModel().rows

  const virtualizer = useVirtualizer({
    count: rows.length,
    getScrollElement: () => parentRef.current,
    estimateSize: () => rowHeight,
    overscan: 10,
  })

  const gridTemplate = `repeat(${columns.length}, minmax(120px, 1fr))`

  return (
    <div ref={parentRef} className="overflow-auto rounded-lg border bg-card text-sm" style={{ height }}>
      <div className="sticky top-0 z-10 grid border-b bg-muted font-medium text-muted-foreground" style={{ gridTemplateColumns: gridTemplate }}>
        {table.getFlatHeaders().map((header) => (
          <button
            key={header.id}
            type="button"
            className="h-10 px-3 text-left hover:text-foreground"
            onClick={header.column.getToggleSortingHandler()}
          >
            {flexRender(header.column.columnDef.header, header.getContext())}
            {{ asc: ' ▲', desc: ' ▼' }[header.column.getIsSorted() as string] ?? ''}
          </button>
        ))}
      </div>
      <div className="relative" style={{ height: virtualizer.getTotalSize() }}>
        {virtualizer.getVirtualItems().map((vRow) => {
          const row = rows[vRow.index]
          return (
            <div
              key={row.id}
              className={cn('absolute left-0 grid w-full items-center border-b hover:bg-muted/40')}
              style={{ gridTemplateColumns: gridTemplate, height: vRow.size, transform: `translateY(${vRow.start}px)` }}
            >
              {row.getVisibleCells().map((cell) => (
                <div key={cell.id} className="truncate px-3">
                  {flexRender(cell.column.columnDef.cell, cell.getContext())}
                </div>
              ))}
            </div>
          )
        })}
      </div>
    </div>
  )
}
