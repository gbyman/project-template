import { Badge } from '@/shared/ui/badge'
import { BATCH_STATUS_LABEL, isRunning, type BatchStatus } from './types'

function variantOf(status: BatchStatus) {
  if (status === 'COMPLETED') return 'success'
  if (status === 'FAILED' || status === 'ABANDONED') return 'destructive'
  if (isRunning(status)) return 'secondary'
  return 'outline'
}

export function StatusBadge({ status }: { status: BatchStatus }) {
  return <Badge variant={variantOf(status)}>{BATCH_STATUS_LABEL[status] ?? status}</Badge>
}
