import { useMemo, useState, type FormEvent } from 'react'
import type { ColumnDef } from '@tanstack/react-table'
import { RotateCcw, Search, ShieldCheck } from 'lucide-react'
import { Badge } from '@/shared/ui/badge'
import { Button } from '@/shared/ui/button'
import { Card, CardContent } from '@/shared/ui/card'
import { Input } from '@/shared/ui/input'
import { Label } from '@/shared/ui/label'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/shared/ui/select'
import { DataTable } from '@/shared/components/data-table/DataTable'
import { ALL } from '@/shared/components/data-table/sorting'
import { PageHeader } from '@/shared/components/PageHeader'
import type { PageParams } from '@/shared/api/types'
import { daysAgo, formatDateTimeSeconds, today } from '@/shared/lib/date'
import { useAuditLogs, useVerifyAuditLogs, verifyRangeTooLong } from './api'
import {
  actionLabel,
  AUDIT_ACTIONS,
  AUDIT_RESULT_LABEL,
  AUDIT_RESULTS,
  type AuditLogRow,
  type AuditLogSearch,
  type AuditResult,
} from './types'

function initialSearch(): AuditLogSearch {
  return { from: daysAgo(6), to: today(), actor: '', action: undefined, result: undefined, target: '' }
}

function formatTarget(row: AuditLogRow): string {
  if (!row.targetType && !row.targetIds) return '-'
  return [row.targetType, row.targetIds].filter(Boolean).join(': ')
}

/** 감사 로그 (ADMIN) - 개인정보 접속기록 조회·무결성 확인. 이 화면의 조회·확인도 기록된다 */
export default function AuditLogPage() {
  const [form, setForm] = useState<AuditLogSearch>(initialSearch)
  const [search, setSearch] = useState<AuditLogSearch>(form)
  const [pageParams, setPageParams] = useState<PageParams>({ page: 0, size: 20 })
  const { data, isFetching } = useAuditLogs(search, pageParams)
  const verifyMutation = useVerifyAuditLogs()
  const tooLong = verifyRangeTooLong(search.from, search.to)

  const columns = useMemo<ColumnDef<AuditLogRow, unknown>[]>(
    () => [
      {
        accessorKey: 'occurredAt',
        header: '일시',
        meta: { className: 'tabular-nums text-muted-foreground whitespace-nowrap' },
        cell: ({ row }) => formatDateTimeSeconds(row.original.occurredAt),
      },
      { accessorKey: 'actorLoginId', header: '아이디', meta: { className: 'font-medium' } },
      { accessorKey: 'actorRole', header: '역할', cell: ({ row }) => row.original.actorRole ?? '-' },
      { accessorKey: 'clientIp', header: 'IP', meta: { className: 'tabular-nums' }, cell: ({ row }) => row.original.clientIp ?? '-' },
      { accessorKey: 'action', header: '행위', cell: ({ row }) => actionLabel(row.original.action) },
      {
        id: 'target',
        header: '대상',
        meta: { className: 'max-w-64 truncate' },
        cell: ({ row }) => <span title={row.original.detail ?? undefined}>{formatTarget(row.original)}</span>,
      },
      { accessorKey: 'targetCount', header: '건수', meta: { className: 'tabular-nums' }, cell: ({ row }) => row.original.targetCount ?? '-' },
      { accessorKey: 'reason', header: '사유', cell: ({ row }) => row.original.reason ?? '-' },
      {
        accessorKey: 'result',
        header: '결과',
        cell: ({ row }) => (
          <Badge variant={row.original.result === 'SUCCESS' ? 'success' : 'destructive'}>
            {AUDIT_RESULT_LABEL[row.original.result]}
            {row.original.errorCode ? ` ${row.original.errorCode}` : ''}
          </Badge>
        ),
      },
    ],
    [],
  )

  const onSearch = (e: FormEvent) => {
    e.preventDefault()
    setSearch({ ...form, actor: form.actor?.trim(), target: form.target?.trim() })
    setPageParams((p) => ({ ...p, page: 0 }))
    verifyMutation.reset()
  }

  const onReset = () => {
    const initial = initialSearch()
    setForm(initial)
    setSearch(initial)
    setPageParams((p) => ({ ...p, page: 0 }))
    verifyMutation.reset()
  }

  const onVerify = () => {
    verifyMutation.mutate({ from: search.from, to: search.to })
  }

  const verified = verifyMutation.data

  return (
    <div>
      <PageHeader
        title="감사 로그"
        description="개인정보 접속기록 - 누가 언제 어디서 어떤 정보를 처리했는지. 월 1회 이상 점검하고, 무결성 확인으로 변조·삭제를 찾습니다."
        actions={
          <Button variant="outline" onClick={onVerify} disabled={tooLong} loading={verifyMutation.isPending}>
            <ShieldCheck /> 무결성 확인
          </Button>
        }
      />

      <div className="mb-3 text-sm" aria-live="polite">
        {tooLong && <p className="text-muted-foreground">무결성 확인은 31일 이내 기간만 가능합니다.</p>}
        {verified?.valid && <p className="text-muted-foreground">{verified.checked}건 확인, 이상 없음</p>}
        {verified && !verified.valid && (
          <p className="font-medium text-destructive">#{verified.firstBrokenId} 부터 기록이 맞지 않습니다</p>
        )}
      </div>

      <Card className="mb-4">
        <CardContent className="pt-5">
          <form onSubmit={onSearch} className="grid gap-3 md:grid-cols-[150px_150px_1fr_160px_120px_1fr_auto] md:items-end">
            <div className="grid gap-1.5">
              <Label htmlFor="from">시작일</Label>
              <Input id="from" type="date" value={form.from} onChange={(e) => setForm((f) => ({ ...f, from: e.target.value }))} />
            </div>
            <div className="grid gap-1.5">
              <Label htmlFor="to">종료일</Label>
              <Input id="to" type="date" value={form.to} onChange={(e) => setForm((f) => ({ ...f, to: e.target.value }))} />
            </div>
            <div className="grid gap-1.5">
              <Label htmlFor="actor">아이디</Label>
              <Input id="actor" value={form.actor ?? ''} onChange={(e) => setForm((f) => ({ ...f, actor: e.target.value }))} />
            </div>
            <div className="grid gap-1.5">
              <Label>행위</Label>
              <Select
                value={form.action ?? ALL}
                onValueChange={(v) => setForm((f) => ({ ...f, action: v === ALL ? undefined : v }))}
              >
                <SelectTrigger aria-label="행위">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectItem value={ALL}>전체</SelectItem>
                  {AUDIT_ACTIONS.map((code) => (
                    <SelectItem key={code} value={code}>
                      {actionLabel(code)}
                    </SelectItem>
                  ))}
                </SelectContent>
              </Select>
            </div>
            <div className="grid gap-1.5">
              <Label>결과</Label>
              <Select
                value={form.result ?? ALL}
                onValueChange={(v) => setForm((f) => ({ ...f, result: v === ALL ? undefined : (v as AuditResult) }))}
              >
                <SelectTrigger aria-label="결과">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectItem value={ALL}>전체</SelectItem>
                  {AUDIT_RESULTS.map((r) => (
                    <SelectItem key={r} value={r}>
                      {AUDIT_RESULT_LABEL[r]}
                    </SelectItem>
                  ))}
                </SelectContent>
              </Select>
            </div>
            <div className="grid gap-1.5">
              <Label htmlFor="target">대상</Label>
              <Input
                id="target"
                placeholder="정보주체 아이디 등"
                value={form.target ?? ''}
                onChange={(e) => setForm((f) => ({ ...f, target: e.target.value }))}
              />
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
        emptyMessage="감사 기록이 없습니다."
        getRowId={(r) => String(r.id)}
        onPageChange={(page) => setPageParams((p) => ({ ...p, page }))}
        onPageSizeChange={(size) => setPageParams((p) => ({ ...p, size, page: 0 }))}
      />
    </div>
  )
}
