import { useMemo } from 'react'
import type { ColumnDef } from '@tanstack/react-table'
import { PageHeader } from '@/shared/components/PageHeader'
import { VirtualTable } from '@/shared/components/data-table/VirtualTable'
import { formatNumber } from '@/shared/lib/format'

interface Row {
  id: number
  name: string
  department: string
  amount: number
  status: string
}

const DEPARTMENTS = ['영업', '개발', '인사', '재무', '운영']
const STATUSES = ['승인', '대기', '반려']

/** [예시] 50,000행 클라이언트 가상 스크롤 그리드 */
export default function VirtualTablePage() {
  const data = useMemo<Row[]>(
    () =>
      Array.from({ length: 50_000 }, (_, i) => ({
        id: i + 1,
        name: `항목 ${i + 1}`,
        department: DEPARTMENTS[i % DEPARTMENTS.length],
        amount: ((i * 7919) % 1_000_000) + 1000,
        status: STATUSES[i % STATUSES.length],
      })),
    [],
  )

  const columns = useMemo<ColumnDef<Row, unknown>[]>(
    () => [
      { accessorKey: 'id', header: 'ID' },
      { accessorKey: 'name', header: '이름' },
      { accessorKey: 'department', header: '부서' },
      { accessorKey: 'amount', header: '금액', cell: ({ getValue }) => formatNumber(getValue() as number) },
      { accessorKey: 'status', header: '상태' },
    ],
    [],
  )

  return (
    <div>
      <PageHeader
        title="대용량 그리드 예시"
        description="TanStack Table + Virtual: 50,000행을 화면에 보이는 행만 렌더링 (헤더 클릭 시 클라이언트 정렬)"
      />
      <VirtualTable columns={columns} data={data} height={620} />
    </div>
  )
}
