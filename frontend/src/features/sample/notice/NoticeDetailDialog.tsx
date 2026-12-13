import { useState } from 'react'
import { toast } from 'sonner'
import { Pin } from 'lucide-react'
import { Badge } from '@/shared/ui/badge'
import { Button } from '@/shared/ui/button'
import { ConfirmDialog } from '@/shared/ui/alert-dialog'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/shared/ui/dialog'
import { Skeleton } from '@/shared/ui/skeleton'
import { formatDateTime } from '@/shared/lib/date'
import { formatNumber } from '@/shared/lib/format'
import { errorMessage } from '@/shared/lib/form'
import { isAdmin, useAuthStore } from '@/shared/auth/authStore'
import { useDeleteNotice, useNoticeDetail } from './api'
import { CATEGORY_LABEL, type NoticeDetail } from './types'

interface Props {
  noticeId: number | null
  onClose: () => void
  onEdit: (notice: NoticeDetail) => void
}

export function NoticeDetailDialog({ noticeId, onClose, onEdit }: Props) {
  const { data, isError, error } = useNoticeDetail(noticeId)
  const deleteMutation = useDeleteNotice()
  const user = useAuthStore((s) => s.user)
  const admin = isAdmin(user)
  // 버튼 노출은 UX 용 (실제 권한은 백엔드 NoticeService 가 강제): 수정 = 작성자 또는 ADMIN, 삭제 = ADMIN
  const canEdit = admin || (data != null && data.createdBy === user?.loginId)
  const [confirmOpen, setConfirmOpen] = useState(false)

  const handleDelete = async () => {
    if (!data) return
    try {
      await deleteMutation.mutateAsync(data.id)
      toast.success('삭제되었습니다.')
      onClose()
    } catch {
      /* 에러 토스트는 전역(MutationCache) 처리 - 상세 화면은 그대로 둔다 */
    }
  }

  return (
    <>
      <Dialog open={noticeId != null} onOpenChange={(o) => !o && onClose()}>
        <DialogContent className="sm:max-w-2xl">
          {isError && !data ? (
            <>
              <DialogHeader>
                <DialogTitle>공지사항을 불러오지 못했습니다</DialogTitle>
                <DialogDescription>{errorMessage(error, '잠시 후 다시 시도해 주세요.')}</DialogDescription>
              </DialogHeader>
              <DialogFooter>
                <Button onClick={onClose}>닫기</Button>
              </DialogFooter>
            </>
          ) : !data ? (
            <div className="grid gap-3">
              <Skeleton className="h-6 w-2/3" />
              <Skeleton className="h-4 w-1/3" />
              <Skeleton className="h-40 w-full" />
            </div>
          ) : (
            <>
              <DialogHeader>
                <div className="flex items-center gap-2">
                  <Badge variant="secondary">{CATEGORY_LABEL[data.category]}</Badge>
                  {data.pinned && (
                    <Badge>
                      <Pin className="size-3" /> 고정
                    </Badge>
                  )}
                </div>
                <DialogTitle className="text-xl">{data.title}</DialogTitle>
                <DialogDescription>
                  {data.createdBy} · {formatDateTime(data.createdAt)} · 조회 {formatNumber(data.viewCount)}
                </DialogDescription>
              </DialogHeader>
              <div className="min-h-32 rounded-md bg-muted/40 p-4 text-sm leading-relaxed whitespace-pre-wrap">
                {data.content}
              </div>
              <DialogFooter>
                {admin && (
                  <Button variant="destructive" onClick={() => setConfirmOpen(true)} loading={deleteMutation.isPending}>
                    삭제
                  </Button>
                )}
                {canEdit && (
                  <Button variant="outline" onClick={() => onEdit(data)}>
                    수정
                  </Button>
                )}
                <Button onClick={onClose}>닫기</Button>
              </DialogFooter>
            </>
          )}
        </DialogContent>
      </Dialog>

      <ConfirmDialog
        open={confirmOpen}
        onOpenChange={setConfirmOpen}
        title="공지사항을 삭제할까요?"
        description="삭제한 공지사항은 복구할 수 없습니다."
        confirmText="삭제"
        destructive
        onConfirm={handleDelete}
      />
    </>
  )
}
