import { useRef } from 'react'
import { ConfirmDialog } from '@/shared/ui/alert-dialog'

interface Props {
  open: boolean
  remainingSeconds: number
  onExtend: () => void
  onLogout: () => void
}

/** useIdleTimeout() 과 함께 쓰는 무활동 자동 로그아웃 경고 모달 */
export function IdleTimeoutDialog({ open, remainingSeconds, onExtend, onLogout }: Props) {
  const extendedRef = useRef(false)

  return (
    <ConfirmDialog
      open={open}
      onOpenChange={(nextOpen) => {
        if (!nextOpen) {
          if (extendedRef.current) {
            extendedRef.current = false
            return
          }
          onLogout()
        }
      }}
      title="세션 만료 안내"
      description={`장시간 활동이 없어 ${remainingSeconds}초 후 자동으로 로그아웃됩니다. 계속 사용하시려면 세션을 연장해 주세요.`}
      confirmText="세션 연장"
      cancelText="로그아웃"
      onConfirm={() => {
        extendedRef.current = true
        onExtend()
      }}
    />
  )
}
