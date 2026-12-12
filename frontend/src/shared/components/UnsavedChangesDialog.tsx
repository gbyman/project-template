import { useRef } from 'react'
import { ConfirmDialog } from '@/shared/ui/alert-dialog'

interface Props {
  blocked: boolean
  onProceed: () => void
  onCancel: () => void
  title?: string
  description?: string
  confirmText?: string
  cancelText?: string
}

/** useUnsavedChanges() 와 함께 쓰는 페이지 이탈 확인 모달 */
export function UnsavedChangesDialog({
  blocked,
  onProceed,
  onCancel,
  title = '저장하지 않은 변경사항이 있습니다',
  description = '이 페이지를 나가면 작성 중인 내용이 사라집니다. 계속 이동하시겠습니까?',
  confirmText = '나가기',
  cancelText = '계속 작성',
}: Props) {
  const proceedingRef = useRef(false)

  return (
    <ConfirmDialog
      open={blocked}
      onOpenChange={(open) => {
        if (!open) {
          if (proceedingRef.current) {
            proceedingRef.current = false
            return
          }
          onCancel()
        }
      }}
      title={title}
      description={description}
      confirmText={confirmText}
      cancelText={cancelText}
      destructive
      onConfirm={() => {
        proceedingRef.current = true
        onProceed()
      }}
    />
  )
}
