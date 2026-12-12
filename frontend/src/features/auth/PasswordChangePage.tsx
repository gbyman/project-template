import { useMutation } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { useLocation, useNavigate } from 'react-router'
import { toast } from 'sonner'
import { Button } from '@/shared/ui/button'
import { Input } from '@/shared/ui/input'
import { Card, CardContent } from '@/shared/ui/card'
import { FormField } from '@/shared/components/FormField'
import { PageHeader } from '@/shared/components/PageHeader'
import { applyFieldErrors } from '@/shared/lib/form'
import {
  passwordSchema,
  PASSWORD_RULE,
  PASSWORD_SAME_AS_CURRENT_MESSAGE,
  PASSWORD_SAME_AS_LOGIN_ID_MESSAGE,
} from '@/shared/lib/password'
import { changePassword } from './api'
import { safeRedirectPath } from './redirect'
import { useAuthStore } from '@/shared/auth/authStore'

/** 아이디와 같은지·현재와 같은지는 백엔드 AuthService.changePassword 도 검사한다 */
function buildSchema(loginId: string) {
  return z
    .object({
      currentPassword: z.string().min(1, '현재 비밀번호를 입력하세요.'),
      newPassword: passwordSchema,
      confirm: z.string(),
    })
    .superRefine((v, ctx) => {
      if (v.newPassword === loginId) {
        ctx.addIssue({ code: 'custom', path: ['newPassword'], message: PASSWORD_SAME_AS_LOGIN_ID_MESSAGE })
      } else if (v.newPassword === v.currentPassword) {
        ctx.addIssue({ code: 'custom', path: ['newPassword'], message: PASSWORD_SAME_AS_CURRENT_MESSAGE })
      }
      if (v.confirm !== v.newPassword) {
        ctx.addIssue({ code: 'custom', path: ['confirm'], message: '비밀번호가 일치하지 않습니다.' })
      }
    })
}
type FormValues = z.infer<ReturnType<typeof buildSchema>>

/** 본인 비밀번호 변경 - 강제 변경(첫 로그인·관리자 초기화)과 자발적 변경 공용 */
export default function PasswordChangePage() {
  const user = useAuthStore((s) => s.user)
  const navigate = useNavigate()
  const state = useLocation().state as { from?: string; voluntary?: boolean } | null
  const from = safeRedirectPath(state?.from)
  const voluntary = Boolean(state?.voluntary && !user?.passwordChangeRequired)
  const mutation = useMutation({
    mutationFn: (v: FormValues) => changePassword(v.currentPassword, v.newPassword),
  })

  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({
    resolver: zodResolver(buildSchema(user?.loginId ?? '')),
    defaultValues: { currentPassword: '', newPassword: '', confirm: '' },
  })

  const onSubmit = async (values: FormValues) => {
    try {
      await mutation.mutateAsync(values)
      toast.success('비밀번호를 변경했습니다.')
      if (voluntary) {
        navigate(-1)
      } else {
        navigate(from, { replace: true })
      }
    } catch (e) {
      // 서버 필드 오류(A104 현재 비밀번호 · 규칙 위반)를 폼 필드에 매핑. 그 외 토스트는 전역 처리
      applyFieldErrors(e, setError)
    }
  }

  return (
    <div className="max-w-md">
      <PageHeader title="비밀번호 변경" description={PASSWORD_RULE} />
      {user?.passwordChangeRequired && (
        <p className="mb-4 rounded-md border bg-muted px-4 py-3 text-sm">
          처음 로그인했거나 관리자가 초기화한 비밀번호입니다. 새 비밀번호로 바꿔 주세요.
        </p>
      )}
      <Card>
        <CardContent className="py-6">
          <form className="grid gap-4" onSubmit={handleSubmit(onSubmit)} noValidate>
            <FormField label="현재 비밀번호" htmlFor="currentPassword" error={errors.currentPassword?.message}>
              <Input
                id="currentPassword"
                type="password"
                autoComplete="current-password"
                aria-invalid={!!errors.currentPassword}
                {...register('currentPassword')}
              />
            </FormField>
            <FormField label="새 비밀번호" htmlFor="newPassword" error={errors.newPassword?.message}>
              <Input
                id="newPassword"
                type="password"
                autoComplete="new-password"
                aria-invalid={!!errors.newPassword}
                {...register('newPassword')}
              />
            </FormField>
            <FormField label="새 비밀번호 확인" htmlFor="confirm" error={errors.confirm?.message}>
              <Input
                id="confirm"
                type="password"
                autoComplete="new-password"
                aria-invalid={!!errors.confirm}
                {...register('confirm')}
              />
            </FormField>
            <Button type="submit" loading={isSubmitting} className="w-full">
              변경
            </Button>
          </form>
        </CardContent>
      </Card>
    </div>
  )
}
