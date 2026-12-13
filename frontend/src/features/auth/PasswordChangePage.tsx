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
import { changePassword } from './api'
import { safeRedirectPath } from './redirect'
import { useAuthStore } from '@/shared/auth/authStore'

const schema = z
  .object({ currentPassword: z.string(), newPassword: z.string(), confirm: z.string() })
  .refine(({ newPassword, confirm }) => newPassword === confirm, {
    path: ['confirm'],
    message: '비밀번호가 일치하지 않습니다.',
  })
type FormValues = z.infer<typeof schema>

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
    resolver: zodResolver(schema),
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
      <PageHeader title="비밀번호 변경" description="현재 비밀번호와 새 비밀번호를 입력하세요." />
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
