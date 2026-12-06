import { useEffect } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { toast } from 'sonner'
import { Button } from '@/shared/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/shared/ui/dialog'
import { Input } from '@/shared/ui/input'
import { FormField } from '@/shared/components/FormField'
import { isApiError } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/form'
import { ACCESS_REASON_MAX, accessReasonSchema } from '@/shared/lib/accessReason'

interface Props {
  open: boolean
  onOpenChange: (open: boolean) => void
  title?: string
  /** 사유(trim)로 다운로드. 실패하면 throw - 사유 오류는 입력칸에, 그 밖은 토스트로 보여주고 창을 유지한다 */
  onConfirm: (reason: string) => Promise<void>
}

const schema = z.object({ reason: accessReasonSchema })
type FormValues = z.infer<typeof schema>

/**
 * 개인정보 다운로드 사유 입력 - 사유는 감사 로그에 남는다 (백엔드 @AuditLog(requireReason = true)).
 * <pre>
 * <AccessReasonDialog open={open} onOpenChange={setOpen} onConfirm={(reason) => downloadUserExcel(search, reason)} />
 * </pre>
 */
export function AccessReasonDialog({ open, onOpenChange, title = '개인정보 다운로드', onConfirm }: Props) {
  const {
    register,
    handleSubmit,
    reset,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({ resolver: zodResolver(schema), defaultValues: { reason: '' } })

  useEffect(() => {
    if (open) reset({ reason: '' })
  }, [open, reset])

  const onSubmit = async (values: FormValues) => {
    try {
      await onConfirm(values.reason)
      onOpenChange(false)
    } catch (e) {
      const reasonError = isApiError(e) ? e.fieldErrors.find((fe) => fe.field === 'reason') : undefined
      if (reasonError) {
        setError('reason', { message: reasonError.reason })
      } else {
        toast.error(errorMessage(e, '다운로드에 실패했습니다.'))
      }
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>{title}</DialogTitle>
          <DialogDescription>
            개인정보가 포함된 파일입니다. 다운로드 사유는 접속기록(감사 로그)에 남습니다.
          </DialogDescription>
        </DialogHeader>
        <form id="access-reason-form" className="grid gap-4" onSubmit={handleSubmit(onSubmit)} noValidate>
          <FormField label="다운로드 사유" htmlFor="access-reason" required error={errors.reason?.message}>
            <Input
              id="access-reason"
              placeholder="예: 월간 회원 현황 점검"
              maxLength={ACCESS_REASON_MAX + 100}
              aria-invalid={!!errors.reason}
              {...register('reason')}
            />
          </FormField>
        </form>
        <DialogFooter>
          <Button variant="outline" onClick={() => onOpenChange(false)}>
            취소
          </Button>
          <Button type="submit" form="access-reason-form" loading={isSubmitting}>
            다운로드
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
