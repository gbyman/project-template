import { useState } from 'react'
import { toast } from 'sonner'
import { Button } from '@/shared/ui/button'
import { ConfirmDialog } from '@/shared/ui/alert-dialog'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/shared/ui/dialog'
import { Skeleton } from '@/shared/ui/skeleton'
import { QueryError } from '@/shared/components/QueryError'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/shared/ui/table'
import { formatDateTime, minutesSince } from '@/shared/lib/date'
import { useBatchExecution, useRecoverExecution } from './api'
import { formatElapsed, formatParams } from './format'
import { StatusBadge } from './StatusBadge'
import { isRunning, type BatchExecutionRow } from './types'

interface Props {
  /** 볼 실행 id (null 이면 닫힘) */
  executionId: number | null
  onOpenChange: (open: boolean) => void
  /** "같은 값으로 다시 실행" - 등록된 배치(manualName)일 때만 버튼이 나온다 */
  onRerun?: (row: BatchExecutionRow) => void
}

const RECOVER_DESCRIPTION =
  '서버가 멈춰 끝나지 못한 실행만 정리하세요. 실제로 실행 중이면 같은 배치가 겹쳐 실행될 수 있습니다.'

/** 실행 상세 - 요약·실행 값·단계별 결과·실패 메시지. 실행 중이면 멈춘 실행 정리 */
export function BatchExecutionDialog({ executionId, onOpenChange, onRerun }: Props) {
  const { data, error } = useBatchExecution(executionId)
  const recoverMutation = useRecoverExecution()
  const [confirmRecover, setConfirmRecover] = useState(false)
  const execution = data?.execution
  const running = execution != null && isRunning(execution.status)

  const onRecover = async () => {
    if (!execution) return
    try {
      await recoverMutation.mutateAsync(execution.id)
      toast.success('실행을 정리했습니다.')
    } catch {
      // 오류 토스트(B002 등)는 QueryClient 전역 onError 가 처리
    }
  }

  return (
    <Dialog open={executionId != null} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-3xl">
        <DialogHeader>
          <DialogTitle>실행 상세 #{executionId}</DialogTitle>
          <DialogDescription>{execution?.jobName ?? ''}</DialogDescription>
        </DialogHeader>

        {error && !data ? (
          <QueryError error={error} fallback="실행 상세를 불러오지 못했습니다." />
        ) : !data || !execution ? (
          <Skeleton className="h-40 w-full" />
        ) : (
          <div className="grid gap-4 text-sm">
            <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1.5 sm:grid-cols-[auto_1fr_auto_1fr]">
              <dt className="text-muted-foreground">상태</dt>
              <dd>
                <StatusBadge status={execution.status} />
              </dd>
              <dt className="text-muted-foreground">실행자</dt>
              <dd>{execution.requestedBy ?? '정기'}</dd>
              <dt className="text-muted-foreground">시작</dt>
              <dd className="tabular-nums">{formatDateTime(execution.startTime)}</dd>
              <dt className="text-muted-foreground">끝</dt>
              <dd className="tabular-nums">{formatDateTime(execution.endTime)}</dd>
              <dt className="text-muted-foreground">소요</dt>
              <dd className="tabular-nums">{formatElapsed(execution.elapsedMs)}</dd>
              <dt className="text-muted-foreground">실행 값</dt>
              <dd className="break-all">{formatParams(execution.parameters)}</dd>
            </dl>

            {running && (
              <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border p-3">
                <span className="text-muted-foreground">
                  {data.lastUpdated
                    ? `마지막 갱신 ${minutesSince(data.lastUpdated)}분 전 (${formatDateTime(data.lastUpdated)})`
                    : '마지막 갱신 기록 없음'}
                </span>
                <Button size="sm" variant="destructive" onClick={() => setConfirmRecover(true)}>
                  멈춘 실행 정리
                </Button>
              </div>
            )}

            <div className="overflow-x-auto rounded-md border">
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>단계</TableHead>
                    <TableHead>상태</TableHead>
                    <TableHead className="text-right">읽기</TableHead>
                    <TableHead className="text-right">쓰기</TableHead>
                    <TableHead className="text-right">제외</TableHead>
                    <TableHead className="text-right">건너뜀</TableHead>
                    <TableHead className="text-right">커밋</TableHead>
                    <TableHead className="text-right">롤백</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {data.steps.length === 0 ? (
                    <TableRow>
                      <TableCell colSpan={8} className="text-center text-muted-foreground">
                        단계 기록이 없습니다.
                      </TableCell>
                    </TableRow>
                  ) : (
                    data.steps.map((s) => (
                      <TableRow key={s.name}>
                        <TableCell className="font-medium">{s.name}</TableCell>
                        <TableCell>
                          <StatusBadge status={s.status} />
                        </TableCell>
                        <TableCell className="text-right tabular-nums">{s.readCount}</TableCell>
                        <TableCell className="text-right tabular-nums">{s.writeCount}</TableCell>
                        <TableCell className="text-right tabular-nums">{s.filterCount}</TableCell>
                        <TableCell className="text-right tabular-nums">{s.skipCount}</TableCell>
                        <TableCell className="text-right tabular-nums">{s.commitCount}</TableCell>
                        <TableCell className="text-right tabular-nums">{s.rollbackCount}</TableCell>
                      </TableRow>
                    ))
                  )}
                </TableBody>
              </Table>
            </div>

            {data.exitMessage && (
              <details className="rounded-md border p-3">
                <summary className="cursor-pointer text-muted-foreground">실패 메시지</summary>
                <pre className="mt-2 max-h-64 overflow-auto text-xs whitespace-pre-wrap">{data.exitMessage}</pre>
              </details>
            )}
          </div>
        )}

        <DialogFooter>
          {execution?.manualName && onRerun && (
            <Button variant="outline" onClick={() => onRerun(execution)}>
              같은 값으로 다시 실행
            </Button>
          )}
          <Button onClick={() => onOpenChange(false)}>닫기</Button>
        </DialogFooter>
      </DialogContent>

      <ConfirmDialog
        open={confirmRecover}
        onOpenChange={setConfirmRecover}
        title="멈춘 실행 정리"
        description={RECOVER_DESCRIPTION}
        confirmText="정리"
        destructive
        onConfirm={onRecover}
      />
    </Dialog>
  )
}
