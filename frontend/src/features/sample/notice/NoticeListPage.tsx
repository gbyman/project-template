import { useMemo, useState } from 'react'
import type { ColumnDef } from '@tanstack/react-table'
import { Download, Pin, Plus } from 'lucide-react'
import { toast } from 'sonner'
import { Badge } from '@/shared/ui/badge'
import { Button } from '@/shared/ui/button'
import { Card, CardContent } from '@/shared/ui/card'
import { Input } from '@/shared/ui/input'
import { DataTable } from '@/shared/components/data-table/DataTable'
import { FilterSelect } from '@/shared/components/FilterSelect'
import { FormField } from '@/shared/components/FormField'
import { SearchActions } from '@/shared/components/SearchActions'
import { dateParam, enumParam, useListSearch } from '@/shared/hooks/useListSearch'
import { PageHeader } from '@/shared/components/PageHeader'
import { formatDateTime } from '@/shared/lib/date'
import { errorMessage } from '@/shared/lib/form'
import { formatNumber } from '@/shared/lib/utils'
import { downloadNoticeExcel, noticeKeys, useNoticeList } from './api'
import { NoticeDetailDialog } from './NoticeDetailDialog'
import { NoticeFormDialog } from './NoticeFormDialog'
import {
  CATEGORY_LABEL,
  NOTICE_CATEGORIES,
  type NoticeDetail,
  type NoticeRow,
  type NoticeSearch,
} from './types'

const INITIAL_SEARCH: NoticeSearch = { keyword: '', category: undefined, from: '', to: '' }
const NOTICE_PAGE = { page: 0, size: 20, sort: 'createdAt', direction: 'DESC' as const }

function parseNoticeSearch(params: URLSearchParams, defaults: NoticeSearch): NoticeSearch {
  return {
    keyword: params.get('keyword') ?? defaults.keyword,
    category: enumParam(params, 'category', NOTICE_CATEGORIES, defaults.category),
    from: dateParam(params, 'from', defaults.from ?? ''),
    to: dateParam(params, 'to', defaults.to ?? ''),
  }
}

/**
 * [샘플] 목록 화면 표준 구성
 *   검색 폼(입력값) → [조회] 클릭 시 확정된 조건(search)으로 서버 조회 → DataTable(서버 페이징/정렬)
 *   + 등록/상세/수정/삭제 다이얼로그 + 엑셀 다운로드(현재 조건 기준 전체)
 */
export default function NoticeListPage() {
  const { form, setForm, search, pageParams, onSearch, onReset, tableProps } = useListSearch(
    () => INITIAL_SEARCH,
    {
      page: NOTICE_PAGE,
      normalize: (f) => ({ ...f, keyword: f.keyword?.trim() }),
      parse: parseNoticeSearch,
      listKey: noticeKeys.lists(),
    },
  )

  const [detailId, setDetailId] = useState<number | null>(null)
  const [formOpen, setFormOpen] = useState(false)
  const [editTarget, setEditTarget] = useState<NoticeDetail | null>(null)
  const [downloading, setDownloading] = useState(false)

  const { data, isFetching, error } = useNoticeList(search, pageParams)

  const columns = useMemo<ColumnDef<NoticeRow, unknown>[]>(
    () => [
      {
        accessorKey: 'id',
        header: '번호',
        enableSorting: false,
        meta: { className: 'w-16 text-muted-foreground' },
      },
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

  const onDownload = async () => {
    setDownloading(true)
    try {
      await downloadNoticeExcel(search)
    } catch (e) {
      toast.error(errorMessage(e, '다운로드에 실패했습니다.'))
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
            <FormField label="검색어" htmlFor="keyword">
              <Input
                id="keyword"
                placeholder="제목 또는 내용"
                value={form.keyword ?? ''}
                onChange={(e) => setForm((f) => ({ ...f, keyword: e.target.value }))}
              />
            </FormField>
            <FilterSelect
              label="분류"
              value={form.category}
              options={NOTICE_CATEGORIES}
              optionLabel={(c) => CATEGORY_LABEL[c]}
              onChange={(v) => setForm((f) => ({ ...f, category: v }))}
            />
            <FormField label="작성일">
              <div className="flex items-center gap-1.5">
                <Input
                  type="date"
                  aria-label="작성일 시작"
                  className="w-40"
                  value={form.from ?? ''}
                  onChange={(e) => setForm((f) => ({ ...f, from: e.target.value }))}
                />
                <span className="text-muted-foreground">~</span>
                <Input
                  type="date"
                  aria-label="작성일 종료"
                  className="w-40"
                  value={form.to ?? ''}
                  onChange={(e) => setForm((f) => ({ ...f, to: e.target.value }))}
                />
              </div>
            </FormField>
            <SearchActions onReset={onReset} />
          </form>
        </CardContent>
      </Card>

      <DataTable
        columns={columns}
        data={data?.content ?? []}
        totalElements={data?.totalElements ?? 0}
        loading={isFetching}
        error={error}
        getRowId={(r) => String(r.id)}
        onRowClick={(r) => setDetailId(r.id)}
        {...tableProps}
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
