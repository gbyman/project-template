import { useMemo, useState, type FormEvent } from 'react'
import type { ColumnDef, SortingState } from '@tanstack/react-table'
import { Download, Pin, Plus, RotateCcw, Search } from 'lucide-react'
import { toast } from 'sonner'
import { Badge } from '@/shared/ui/badge'
import { Button } from '@/shared/ui/button'
import { Card, CardContent } from '@/shared/ui/card'
import { Input } from '@/shared/ui/input'
import { Label } from '@/shared/ui/label'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/shared/ui/select'
import { DataTable } from '@/shared/components/data-table/DataTable'
import { PageHeader } from '@/shared/components/PageHeader'
import { isApiError, type PageParams } from '@/shared/api/types'
import { formatDateTime } from '@/shared/lib/date'
import { formatNumber } from '@/shared/lib/utils'
import { downloadNoticeExcel, useNoticeList } from './api'
import { NoticeDetailDialog } from './NoticeDetailDialog'
import { NoticeFormDialog } from './NoticeFormDialog'
import { CATEGORY_LABEL, NOTICE_CATEGORIES, type NoticeCategory, type NoticeDetail, type NoticeRow, type NoticeSearch } from './types'

const ALL = '__ALL__'
const INITIAL_SEARCH: NoticeSearch = { keyword: '', category: undefined, fromDate: '', toDate: '' }

/**
 * [샘플] 목록 화면 표준 구성
 *   검색 폼(입력값) → [조회] 클릭 시 확정된 조건(search)으로 서버 조회 → DataTable(서버 페이징/정렬)
 *   + 등록/상세/수정/삭제 다이얼로그 + 엑셀 다운로드(현재 조건 기준 전체)
 */
export default function NoticeListPage() {
  const [form, setForm] = useState<NoticeSearch>(INITIAL_SEARCH)
  const [search, setSearch] = useState<NoticeSearch>(INITIAL_SEARCH)
  const [pageParams, setPageParams] = useState<PageParams>({ page: 0, size: 20, sort: 'createdAt', direction: 'DESC' })

  const [detailId, setDetailId] = useState<number | null>(null)
  const [formOpen, setFormOpen] = useState(false)
  const [editTarget, setEditTarget] = useState<NoticeDetail | null>(null)
  const [downloading, setDownloading] = useState(false)

  const { data, isFetching } = useNoticeList(search, pageParams)

  const sorting: SortingState = pageParams.sort ? [{ id: pageParams.sort, desc: pageParams.direction === 'DESC' }] : []

  const columns = useMemo<ColumnDef<NoticeRow, unknown>[]>(
    () => [
      { accessorKey: 'id', header: '번호', enableSorting: false, meta: { className: 'w-16 text-muted-foreground' } },
      {
        accessorKey: 'category',
        header: '분류',
        enableSorting: false,
        cell: ({ row }) => <Badge variant="secondary">{CATEGORY_LABEL[row.original.category]}</Badge>,
      },
      {
        accessorKey: 'title',
        header: '제목',
        meta: { className: 'max-w-[480px] truncate' },
        cell: ({ row }) => (
          <span className="inline-flex items-center gap-1.5 font-medium">
            {row.original.pinned && <Pin className="size-3.5 text-primary" />}
            {row.original.title}
          </span>
        ),
      },
      { accessorKey: 'createdBy', header: '작성자', enableSorting: false },
      {
        accessorKey: 'viewCount',
        header: '조회수',
        meta: { className: 'text-right tabular-nums', headerClassName: 'text-right' },
        cell: ({ getValue }) => formatNumber(getValue() as number),
      },
      {
        accessorKey: 'createdAt',
        header: '작성일시',
        meta: { className: 'tabular-nums text-muted-foreground' },
        cell: ({ getValue }) => formatDateTime(getValue() as string),
      },
    ],
    [],
  )

  const onSearch = (e: FormEvent) => {
    e.preventDefault()
    setSearch({ ...form, keyword: form.keyword?.trim() })
    setPageParams((p) => ({ ...p, page: 0 }))
  }

  const onReset = () => {
    setForm(INITIAL_SEARCH)
    setSearch(INITIAL_SEARCH)
    setPageParams((p) => ({ ...p, page: 0 }))
  }

  const onDownload = async () => {
    setDownloading(true)
    try {
      await downloadNoticeExcel(search)
    } catch (e) {
      toast.error(isApiError(e) ? e.displayMessage : '다운로드에 실패했습니다.')
    } finally {
      setDownloading(false)
    }
  }

  return (
    <div>
      <PageHeader
        title="공지사항"
        description="샘플 도메인 - JPA(등록/수정/삭제) + MyBatis(검색/통계/엑셀) 패턴"
        actions={
          <>
            <Button variant="outline" onClick={onDownload} loading={downloading}>
              <Download /> 엑셀
            </Button>
            <Button
              onClick={() => {
                setEditTarget(null)
                setFormOpen(true)
              }}
            >
              <Plus /> 등록
            </Button>
          </>
        }
      />

      <Card className="mb-4">
        <CardContent className="pt-5">
          <form onSubmit={onSearch} className="grid gap-3 md:grid-cols-[1fr_160px_auto_auto] md:items-end">
            <div className="grid gap-1.5">
              <Label htmlFor="keyword">검색어</Label>
              <Input
                id="keyword"
                placeholder="제목 또는 내용"
                value={form.keyword ?? ''}
                onChange={(e) => setForm((f) => ({ ...f, keyword: e.target.value }))}
              />
            </div>
            <div className="grid gap-1.5">
              <Label>분류</Label>
              <Select
                value={form.category ?? ALL}
                onValueChange={(v) => setForm((f) => ({ ...f, category: v === ALL ? undefined : (v as NoticeCategory) }))}
              >
                <SelectTrigger>
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectItem value={ALL}>전체</SelectItem>
                  {NOTICE_CATEGORIES.map((c) => (
                    <SelectItem key={c} value={c}>
                      {CATEGORY_LABEL[c]}
                    </SelectItem>
                  ))}
                </SelectContent>
              </Select>
            </div>
            <div className="grid gap-1.5">
              <Label>작성일</Label>
              <div className="flex items-center gap-1.5">
                <Input
                  type="date"
                  className="w-40"
                  value={form.fromDate ?? ''}
                  onChange={(e) => setForm((f) => ({ ...f, fromDate: e.target.value }))}
                />
                <span className="text-muted-foreground">~</span>
                <Input
                  type="date"
                  className="w-40"
                  value={form.toDate ?? ''}
                  onChange={(e) => setForm((f) => ({ ...f, toDate: e.target.value }))}
                />
              </div>
            </div>
            <div className="flex gap-2">
              <Button type="button" variant="outline" onClick={onReset}>
                <RotateCcw /> 초기화
              </Button>
              <Button type="submit">
                <Search /> 조회
              </Button>
            </div>
          </form>
        </CardContent>
      </Card>

      <DataTable
        columns={columns}
        data={data?.content ?? []}
        totalElements={data?.totalElements ?? 0}
        pageIndex={pageParams.page}
        pageSize={pageParams.size}
        loading={isFetching}
        getRowId={(r) => String(r.id)}
        onRowClick={(r) => setDetailId(r.id)}
        onPageChange={(page) => setPageParams((p) => ({ ...p, page }))}
        onPageSizeChange={(size) => setPageParams((p) => ({ ...p, size, page: 0 }))}
        sorting={sorting}
        onSortingChange={(s) =>
          setPageParams((p) => ({
            ...p,
            page: 0,
            sort: s[0]?.id ?? 'createdAt',
            direction: s[0] ? (s[0].desc ? 'DESC' : 'ASC') : 'DESC',
          }))
        }
      />

      <NoticeDetailDialog
        noticeId={detailId}
        onClose={() => setDetailId(null)}
        onEdit={(n) => {
          setDetailId(null)
          setEditTarget(n)
          setFormOpen(true)
        }}
      />
      <NoticeFormDialog open={formOpen} onOpenChange={setFormOpen} target={editTarget} />
    </div>
  )
}
