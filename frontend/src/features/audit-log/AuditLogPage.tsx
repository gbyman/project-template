import { useMemo, type FormEvent } from 'react'
import type { ColumnDef } from '@tanstack/react-table'
import { ShieldCheck } from 'lucide-react'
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
import { isApiError } from '@/shared/api/types'
import { daysAgo, formatDateTimeSeconds, today } from '@/shared/lib/date'
import { auditLogKeys, useAuditLogs, useVerifyAuditLogs } from './api'
import {
  actionLabel,
  AUDIT_ACTIONS,
  AUDIT_RESULT_LABEL,
  AUDIT_RESULTS,
  type AuditLogRow,
  type AuditLogSearch,
} from './types'

function initialSearch(): AuditLogSearch {
  return { from: daysAgo(6), to: today(), actor: '', action: undefined, result: undefined, target: '' }
}

function parseAuditSearch(params: URLSearchParams, defaults: AuditLogSearch): AuditLogSearch {
  return {
    from: dateParam(params, 'from', defaults.from),
    to: dateParam(params, 'to', defaults.to),
    actor: params.get('actor') ?? defaults.actor,
    action: params.get('action') || defaults.action,
    result: enumParam(params, 'result', AUDIT_RESULTS, defaults.result),
    target: params.get('target') ?? defaults.target,
  }
}

function formatTarget(row: AuditLogRow): string {
  if (!row.targetType && !row.targetIds) return '-'
  return [row.targetType, row.targetIds].filter(Boolean).join(': ')
}

/** 감사 로그 (ADMIN) - 개인정보 접속기록 조회·무결성 확인. 이 화면의 조회·확인도 기록된다 */
export default function AuditLogPage() {
  const list = useListSearch(initialSearch, {
    normalize: (f) => ({ ...f, actor: f.actor?.trim(), target: f.target?.trim() }),
    parse: parseAuditSearch,
    listKey: auditLogKeys.lists(),
  })
  const { form, setForm, search, pageParams, tableProps } = list
  const { data, isFetching, error } = useAuditLogs(search, pageParams)
  const verifyMutation = useVerifyAuditLogs()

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
      {
        accessorKey: 'clientIp',
        header: 'IP',
        meta: { className: 'tabular-nums' },
        cell: ({ row }) => row.original.clientIp ?? '-',
      },
      { accessorKey: 'action', header: '행위', cell: ({ row }) => actionLabel(row.original.action) },
      {
        id: 'target',
        header: '대상',
        meta: { className: 'max-w-64 truncate' },
        cell: ({ row }) => <span title={row.original.detail ?? undefined}>{formatTarget(row.original)}</span>,
      },
      {
        accessorKey: 'targetCount',
        header: '건수',
        meta: { className: 'tabular-nums' },
        cell: ({ row }) => row.original.targetCount ?? '-',
      },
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
    list.onSearch(e)
    verifyMutation.reset()
  }

  const onReset = () => {
    list.onReset()
    verifyMutation.reset()
  }

  const onVerify = () => {
    verifyMutation.mutate({ from: search.from, to: search.to })
  }

  // 확인한 기간이 지금 조건과 같을 때만 결과와 서버의 기간 오류를 보인다.
  const verifiedRange = verifyMutation.variables
  const isCurrentRange = verifiedRange?.from === search.from && verifiedRange?.to === search.to
  const verified = isCurrentRange ? verifyMutation.data : undefined
  const rangeError =
    isCurrentRange && isApiError(verifyMutation.error) ? verifyMutation.error.fieldErrors[0]?.reason : undefined

  return (
    <div>
      <PageHeader
        title="감사 로그"
        description="개인정보 접속기록 - 누가 언제 어디서 어떤 정보를 처리했는지. 월 1회 이상 점검하고, 무결성 확인으로 변조·삭제를 찾습니다."
        actions={
          <Button variant="outline" onClick={onVerify} loading={verifyMutation.isPending}>
            <ShieldCheck /> 무결성 확인
          </Button>
        }
      />

      <div className="mb-3 text-sm" aria-live="polite">
        {rangeError && <p className="text-destructive">{rangeError}</p>}
        {verified?.valid && <p className="text-muted-foreground">{verified.checked}건 확인, 이상 없음</p>}
        {verified && !verified.valid && (
          <p className="font-medium text-destructive">#{verified.firstBrokenId} 부터 기록이 맞지 않습니다</p>
        )}
      </div>

      <Card className="mb-4">
        <CardContent className="pt-5">
          <form
            onSubmit={onSearch}
            className="grid gap-3 md:grid-cols-[150px_150px_1fr_160px_120px_1fr_auto] md:items-end"
          >
            <FormField label="시작일" htmlFor="from">
              <Input
                id="from"
                type="date"
                value={form.from}
                onChange={(e) => setForm((f) => ({ ...f, from: e.target.value }))}
              />
            </FormField>
            <FormField label="종료일" htmlFor="to">
              <Input
                id="to"
                type="date"
                value={form.to}
                onChange={(e) => setForm((f) => ({ ...f, to: e.target.value }))}
              />
            </FormField>
            <FormField label="아이디" htmlFor="actor">
              <Input
                id="actor"
                value={form.actor ?? ''}
                onChange={(e) => setForm((f) => ({ ...f, actor: e.target.value }))}
              />
            </FormField>
            <FilterSelect
              label="행위"
              value={form.action}
              options={AUDIT_ACTIONS}
              optionLabel={actionLabel}
              onChange={(v) => setForm((f) => ({ ...f, action: v }))}
            />
            <FilterSelect
              label="결과"
              value={form.result}
              options={AUDIT_RESULTS}
              optionLabel={(r) => AUDIT_RESULT_LABEL[r]}
              onChange={(v) => setForm((f) => ({ ...f, result: v }))}
            />
            <FormField label="대상" htmlFor="target">
              <Input
                id="target"
                placeholder="정보주체 아이디 등"
                value={form.target ?? ''}
                onChange={(e) => setForm((f) => ({ ...f, target: e.target.value }))}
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
        emptyMessage="감사 기록이 없습니다."
        getRowId={(r) => String(r.id)}
        {...tableProps}
      />
    </div>
  )
}
