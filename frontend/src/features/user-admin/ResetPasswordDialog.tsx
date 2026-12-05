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
import { passwordSchema, PASSWORD_SAME_AS_LOGIN_ID_MESSAGE } from '@/shared/lib/password'
import { useResetUserPassword } from './api'

interface Props {
  /** 대상 아이디. null 이면 닫힘 */
  loginId: string | null
  onOpenChange: (open: boolean) => void
}

/** 비밀번호 초기화 - 대상은 다음 로그인 때 비밀번호를 바꿔야 하고, 로그인 중인 세션은 끊긴다 */
export function ResetPasswordDialog({ loginId, onOpenChange }: Props) {
  const resetMutation = useResetUserPassword()
  const schema = z
    .object({ password: passwordSchema })
    .refine((v) => v.password !== loginId, { path: ['password'], message: PASSWORD_SAME_AS_LOGIN_ID_MESSAGE })
  type FormValues = z.infer<typeof schema>

  const {
    register,
    handleSubmit,
    reset,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({ resolver: zodResolver(schema), defaultValues: { password: '' } })

  useEffect(() => {
    if (loginId) reset({ password: '' })
  }, [loginId, reset])

  const onSubmit = async (values: FormValues) => {
    if (!loginId) return
    try {
      await resetMutation.mutateAsync({ loginId, password: values.password })
      toast.success('비밀번호를 초기화했습니다. 다음 로그인 때 변경해야 합니다.')
      onOpenChange(false)
    } catch (e) {
      if (isApiError(e)) {
        e.fieldErrors.forEach((fe) => setError(fe.field as keyof FormValues, { message: fe.reason }))
      }
    }
  }

  return (
    <Dialog open={loginId != null} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>비밀번호 초기화</DialogTitle>
          <DialogDescription>
            {loginId} 계정의 비밀번호를 바꾸고 잠금을 풉니다. 로그인 중인 세션은 끊기고, 다음 로그인 때 비밀번호를 바꿔야 합니다.
          </DialogDescription>
        </DialogHeader>
        <form id="reset-password-form" className="grid gap-4" onSubmit={handleSubmit(onSubmit)} noValidate>
          <FormField label="새 비밀번호" htmlFor="reset-password" required error={errors.password?.message}>
            <Input
              id="reset-password"
              type="password"
              autoComplete="new-password"
              aria-invalid={!!errors.password}
              {...register('password')}
            />
          </FormField>
        </form>
        <DialogFooter>
          <Button variant="outline" onClick={() => onOpenChange(false)}>
            취소
          </Button>
          <Button type="submit" form="reset-password-form" loading={isSubmitting}>
            초기화
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
