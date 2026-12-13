import { ConfirmDialog } from '@/shared/ui/alert-dialog'

interface Props {
  open: boolean
  remainingSeconds: number
  onExtend: () => void
  onLogout: () => void
}

/**
 * useIdleTimeout() 과 함께 쓰는 무활동 자동 로그아웃 경고 모달.
 * 연장·로그아웃은 버튼으로만 한다 - Esc 로는 닫히지 않는다(작성 중인 내용을 잃지 않게).
 */
export function IdleTimeoutDialog({ open, remainingSeconds, onExtend, onLogout }: Props) {
  return (
    <ConfirmDialog
      open={open}
      onOpenChange={() => {}}
      title="세션 만료 안내"
      description={`장시간 활동이 없어 ${remainingSeconds}초 후 자동으로 로그아웃됩니다. 계속 사용하시려면 세션을 연장해 주세요.`}
      confirmText="세션 연장"
      cancelText="로그아웃"
      onConfirm={onExtend}
      onCancel={onLogout}
    />
  )
}
