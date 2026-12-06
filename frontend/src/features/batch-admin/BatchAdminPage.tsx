import { useCallback, useMemo, useState, type FormEvent } from 'react'
import type { ColumnDef } from '@tanstack/react-table'
import { Play, RotateCcw, Search } from 'lucide-react'
import { Badge } from '@/shared/ui/badge'
import { Button } from '@/shared/ui/button'
import { Card, CardContent } from '@/shared/ui/card'
import { Input } from '@/shared/ui/input'
import { Label } from '@/shared/ui/label'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/shared/ui/select'
import { Skeleton } from '@/shared/ui/skeleton'
import { DataTable } from '@/shared/components/data-table/DataTable'
import { ALL } from '@/shared/components/data-table/sorting'
import { PageHeader } from '@/shared/components/PageHeader'
import type { PageParams } from '@/shared/api/types'
import { formatDateTime } from '@/shared/lib/date'
import { AFTER_RUN_POLL_MS, useBatchExecutions, useBatchJobNames, useBatchJobs } from './api'
import { BatchExecutionDialog } from './BatchExecutionDialog'
import { BatchRunDialog } from './BatchRunDialog'
import { formatElapsed, formatParams } from './format'
import { StatusBadge } from './StatusBadge'
import {
  BATCH_STATUS_LABEL,
  BATCH_STATUSES,
  type BatchExecutionRow,
  type BatchExecutionSearch,
  type BatchJobInfo,
  type BatchStatus,
} from './types'

const INITIAL_SEARCH: BatchExecutionSearch = { jobName: undefined, status: undefined, from: '', to: '' }

type RunTarget = { job: BatchJobInfo; initial?: Record<string, string> }

/** 배치 관리 (ADMIN) - 수동 실행(선언한 입력값 폼), 정기·수동 실행 이력, 상세·다시 실행·멈춘 실행 정리. 권한은 백엔드가 강제 */
export default function BatchAdminPage() {
  const [form, setForm] = useState<BatchExecutionSearch>(INITIAL_SEARCH)
  const [search, setSearch] = useState<BatchExecutionSearch>(INITIAL_SEARCH)
  const [pageParams, setPageParams] = useState<PageParams>({ page: 0, size: 20 })
  const [runTarget, setRunTarget] = useState<RunTarget | null>(null)
  const [detailId, setDetailId] = useState<number | null>(null)
  /** 실행 직후 잠깐 이력·실행 중 표시를 촘촘히 다시 읽는다 (비동기 실행이라 응답 직후에는 기록이 아직 없을 수 있다) */
  const [pollUntil, setPollUntil] = useState<number | undefined>()

  const { data: jobs, isPending: jobsPending } = useBatchJobs(pollUntil)
  const { data: jobNames } = useBatchJobNames()
  const { data, isFetching } = useBatchExecutions(search, pageParams, pollUntil)

  const rerun = useCallback(
    (row: BatchExecutionRow) => {
      const job = jobs?.find((j) => j.name === row.manualName)
      if (!job) return
      setDetailId(null)
      setRunTarget({ job, initial: row.parameters })
    },
    [jobs],
  )

  const columns = useMemo<ColumnDef<BatchExecutionRow, unknown>[]>(
    () => [
      { accessorKey: 'id', header: '#', meta: { className: 'tabular-nums text-muted-foreground' } },
      { accessorKey: 'jobName', header: '배치', meta: { className: 'font-medium' } },
      { id: 'status', header: '상태', cell: ({ row }) => <StatusBadge status={row.original.status} /> },
      {
        accessorKey: 'startTime',
        header: '시작',
        meta: { className: 'tabular-nums text-muted-foreground' },
        cell: ({ row }) => formatDateTime(row.original.startTime ?? row.original.createTime),
      },
      {
        accessorKey: 'elapsedMs',
        header: '소요',
        meta: { className: 'tabular-nums' },
        cell: ({ row }) => formatElapsed(row.original.elapsedMs),
      },
      { accessorKey: 'requestedBy', header: '실행자', cell: ({ row }) => row.original.requestedBy ?? '정기' },
      {
        id: 'parameters',
        header: '실행 값',
        meta: { className: 'max-w-64 truncate text-muted-foreground' },
        cell: ({ row }) => formatParams(row.original.parameters),
      },
      {
        id: 'actions',
        header: '',
        meta: { className: 'text-right', headerClassName: 'text-right' },
        cell: ({ row }) => (
          <span className="inline-flex justify-end gap-1">
            <Button size="sm" variant="outline" onClick={() => setDetailId(row.original.id)}>
              상세
            </Button>
            {row.original.manualName && (
              <Button size="sm" variant="outline" onClick={() => rerun(row.original)}>
                다시 실행
              </Button>
            )}
          </span>
        ),
      },
    ],
    [rerun],
  )

  const onSearch = (e: FormEvent) => {
    e.preventDefault()
    setSearch(form)
    setPageParams((p) => ({ ...p, page: 0 }))
  }

  const onReset = () => {
    setForm(INITIAL_SEARCH)
    setSearch(INITIAL_SEARCH)
    setPageParams((p) => ({ ...p, page: 0 }))
  }

  return (
    <div>
      <PageHeader title="배치 관리" description="화면에서 실행한 배치는 바로 끝나지 않을 수 있습니다. 결과는 실행 이력에서 확인하세요." />

      <section className="mb-6 grid gap-3 md:grid-cols-2 xl:grid-cols-3" aria-label="실행 가능한 배치">
        {jobsPending ? (
          <Skeleton className="h-24 w-full" />
        ) : jobs && jobs.length > 0 ? (
          jobs.map((job) => (
            <Card key={job.name}>
              <CardContent className="flex h-full items-start justify-between gap-3 pt-5">
                <div className="grid gap-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-medium">{job.label}</span>
                    <span className="text-xs text-muted-foreground">{job.name}</span>
                    {job.running && <Badge variant="secondary">실행 중</Badge>}
                  </div>
                  {job.description && <p className="text-sm text-muted-foreground">{job.description}</p>}
                </div>
                <Button size="sm" onClick={() => setRunTarget({ job })} aria-label={`${job.label} 실행`}>
                  <Play /> 실행
                </Button>
              </CardContent>
            </Card>
          ))
        ) : (
          <p className="text-sm text-muted-foreground">등록된 배치가 없습니다. ManualBatchJob 빈을 추가하세요.</p>
        )}
      </section>

      <Card className="mb-4">
        <CardContent className="pt-5">
          <form onSubmit={onSearch} className="grid gap-3 md:grid-cols-[1fr_140px_150px_150px_auto] md:items-end">
            <div className="grid gap-1.5">
              <Label>배치</Label>
              <Select
                value={form.jobName ?? ALL}
                onValueChange={(v) => setForm((f) => ({ ...f, jobName: v === ALL ? undefined : v }))}
              >
                <SelectTrigger aria-label="배치">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectItem value={ALL}>전체</SelectItem>
                  {(jobNames ?? []).map((name) => (
                    <SelectItem key={name} value={name}>
                      {name}
                    </SelectItem>
                  ))}
                </SelectContent>
              </Select>
            </div>
            <div className="grid gap-1.5">
              <Label>상태</Label>
              <Select
                value={form.status ?? ALL}
                onValueChange={(v) => setForm((f) => ({ ...f, status: v === ALL ? undefined : (v as BatchStatus) }))}
              >
                <SelectTrigger aria-label="상태">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectItem value={ALL}>전체</SelectItem>
                  {BATCH_STATUSES.map((s) => (
                    <SelectItem key={s} value={s}>
                      {BATCH_STATUS_LABEL[s]}
                    </SelectItem>
                  ))}
                </SelectContent>
              </Select>
            </div>
            <div className="grid gap-1.5">
              <Label htmlFor="from">시작일</Label>
              <Input id="from" type="date" value={form.from ?? ''} onChange={(e) => setForm((f) => ({ ...f, from: e.target.value }))} />
            </div>
            <div className="grid gap-1.5">
              <Label htmlFor="to">종료일</Label>
              <Input id="to" type="date" value={form.to ?? ''} onChange={(e) => setForm((f) => ({ ...f, to: e.target.value }))} />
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
        emptyMessage="실행 이력이 없습니다."
        getRowId={(r) => String(r.id)}
        onPageChange={(page) => setPageParams((p) => ({ ...p, page }))}
        onPageSizeChange={(size) => setPageParams((p) => ({ ...p, size, page: 0 }))}
      />

      <BatchRunDialog
        job={runTarget?.job ?? null}
        initial={runTarget?.initial}
        onOpenChange={(open) => !open && setRunTarget(null)}
        onStarted={() => setPollUntil(Date.now() + AFTER_RUN_POLL_MS)}
      />
      <BatchExecutionDialog executionId={detailId} onOpenChange={(open) => !open && setDetailId(null)} onRerun={rerun} />
    </div>
  )
}
