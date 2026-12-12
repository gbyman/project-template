import { useCallback, useMemo, useState } from 'react'
import type { ColumnDef } from '@tanstack/react-table'
import { Play } from 'lucide-react'
import { Badge } from '@/shared/ui/badge'
import { toast } from 'sonner'
import { Button } from '@/shared/ui/button'
import { Card, CardContent } from '@/shared/ui/card'
import { Input } from '@/shared/ui/input'
import { Skeleton } from '@/shared/ui/skeleton'
import { DataTable } from '@/shared/components/data-table/DataTable'
import { FilterSelect } from '@/shared/components/FilterSelect'
import { FormField } from '@/shared/components/FormField'
import { SearchActions } from '@/shared/components/SearchActions'
import { dateParam, enumParam, useListSearch } from '@/shared/hooks/useListSearch'
import { PageHeader } from '@/shared/components/PageHeader'
import { QueryError } from '@/shared/components/QueryError'
import { formatDateTime } from '@/shared/lib/date'
import { AFTER_RUN_POLL_MS, batchAdminKeys, useBatchExecutions, useBatchJobNames, useBatchJobs } from './api'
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
} from './types'

const INITIAL_SEARCH: BatchExecutionSearch = { jobName: undefined, status: undefined, from: '', to: '' }

function parseBatchSearch(params: URLSearchParams, defaults: BatchExecutionSearch): BatchExecutionSearch {
  return {
    jobName: params.get('jobName') || defaults.jobName,
    status: enumParam(params, 'status', BATCH_STATUSES, defaults.status),
    from: dateParam(params, 'from', defaults.from ?? ''),
    to: dateParam(params, 'to', defaults.to ?? ''),
  }
}

type RunTarget = { job: BatchJobInfo; initial?: Record<string, string> }

/** 배치 관리 (ADMIN) - 수동 실행(선언한 입력값 폼), 정기·수동 실행 이력, 상세·다시 실행·멈춘 실행 정리. 권한은 백엔드가 강제 */
export default function BatchAdminPage() {
  const { form, setForm, search, pageParams, onSearch, onReset, tableProps } = useListSearch(
    () => INITIAL_SEARCH,
    { parse: parseBatchSearch, listKey: batchAdminKeys.executionLists() },
  )
  const [runTarget, setRunTarget] = useState<RunTarget | null>(null)
  const [detailId, setDetailId] = useState<number | null>(null)
  /** 실행 직후 잠깐 이력·실행 중 표시를 촘촘히 다시 읽는다 (비동기 실행이라 응답 직후에는 기록이 아직 없을 수 있다) */
  const [pollUntil, setPollUntil] = useState<number | undefined>()

  const { data: jobs, isPending: jobsPending, error: jobsError } = useBatchJobs(pollUntil)
  const { data: jobNames } = useBatchJobNames()
  const { data, isFetching, error } = useBatchExecutions(search, pageParams, pollUntil)

  const rerun = useCallback(
    (row: BatchExecutionRow) => {
      const job = jobs?.find((j) => j.name === row.manualName)
      if (!job) {
        toast.error(
          jobs
            ? '등록된 배치 목록에 없어 다시 실행할 수 없습니다.'
            : '배치 목록을 불러오지 못해 다시 실행할 수 없습니다. 잠시 후 다시 시도해 주세요.',
        )
        return
      }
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

  return (
    <div>
      <PageHeader
        title="배치 관리"
        description="화면에서 실행한 배치는 바로 끝나지 않을 수 있습니다. 결과는 실행 이력에서 확인하세요."
      />

      <section className="mb-6 grid gap-3 md:grid-cols-2 xl:grid-cols-3" aria-label="실행 가능한 배치">
        {jobsPending ? (
          <Skeleton className="h-24 w-full" />
        ) : jobsError && !jobs ? (
          <QueryError error={jobsError} fallback="배치 목록을 불러오지 못했습니다." />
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
          <p className="text-sm text-muted-foreground">
            등록된 배치가 없습니다. ManualBatchJob 빈을 추가하세요.
          </p>
        )}
      </section>

      <Card className="mb-4">
        <CardContent className="pt-5">
          <form
            onSubmit={onSearch}
            className="grid gap-3 md:grid-cols-[1fr_140px_150px_150px_auto] md:items-end"
          >
            <FilterSelect
              label="배치"
              value={form.jobName}
              options={jobNames ?? []}
              onChange={(v) => setForm((f) => ({ ...f, jobName: v }))}
            />
            <FilterSelect
              label="상태"
              value={form.status}
              options={BATCH_STATUSES}
              optionLabel={(s) => BATCH_STATUS_LABEL[s]}
              onChange={(v) => setForm((f) => ({ ...f, status: v }))}
            />
            <FormField label="시작일" htmlFor="from">
              <Input
                id="from"
                type="date"
                value={form.from ?? ''}
                onChange={(e) => setForm((f) => ({ ...f, from: e.target.value }))}
              />
            </FormField>
            <FormField label="종료일" htmlFor="to">
              <Input
                id="to"
                type="date"
                value={form.to ?? ''}
                onChange={(e) => setForm((f) => ({ ...f, to: e.target.value }))}
              />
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
        emptyMessage="실행 이력이 없습니다."
        getRowId={(r) => String(r.id)}
        {...tableProps}
      />

      <BatchRunDialog
        job={runTarget?.job ?? null}
        initial={runTarget?.initial}
        onOpenChange={(open) => !open && setRunTarget(null)}
        onStarted={() => setPollUntil(Date.now() + AFTER_RUN_POLL_MS)}
      />
      <BatchExecutionDialog
        executionId={detailId}
        onOpenChange={(open) => !open && setDetailId(null)}
        onRerun={rerun}
      />
    </div>
  )
}
