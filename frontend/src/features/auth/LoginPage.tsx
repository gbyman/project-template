import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Navigate, useLocation, useNavigate } from 'react-router'
import { Button } from '@/shared/ui/button'
import { Input } from '@/shared/ui/input'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/shared/ui/card'
import { Spinner } from '@/shared/ui/skeleton'
import { FormField } from '@/shared/components/FormField'
import { env } from '@/shared/config/env'
import { isApiError } from '@/shared/api/types'
import { applyFieldErrors } from '@/shared/lib/form'
import { login } from './api'
import { safeRedirectPath } from './redirect'
import { LOGIN_ID_MESSAGE, LOGIN_ID_PATTERN } from '@/shared/auth/loginId'
import { useAuthStore } from '@/shared/auth/authStore'

const schema = z.object({
  loginId: z.string().trim().min(1, '아이디를 입력하세요.').regex(LOGIN_ID_PATTERN, LOGIN_ID_MESSAGE),
  password: z.string(),
})
type FormValues = z.infer<typeof schema>

export default function LoginPage() {
  const navigate = useNavigate()
  const location = useLocation()
  const status = useAuthStore((s) => s.status)
  const [serverError, setServerError] = useState<string | null>(null)

  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({ resolver: zodResolver(schema), defaultValues: { loginId: '', password: '' } })

  const from = safeRedirectPath((location.state as { from?: string } | null)?.from)

  if (status === 'initializing') {
    return (
      <main className="flex h-screen items-center justify-center">
        <Spinner className="size-8" />
      </main>
    )
  }
  if (status === 'authenticated') {
    return <Navigate to={from} replace />
  }

  const onSubmit = async (values: FormValues) => {
    setServerError(null)
    try {
      await login(values.loginId, values.password)
      navigate(from, { replace: true })
    } catch (e) {
      if (isApiError(e) && e.fieldErrors.length > 0) {
        applyFieldErrors(e, setError)
        return
      }
      setServerError(isApiError(e) ? e.message : '로그인에 실패했습니다.')
    }
  }

  return (
    <main className="flex min-h-screen items-center justify-center bg-muted/40 p-4">
      <Card className="w-full max-w-sm">
        <CardHeader>
          <CardTitle className="text-xl">{env.appTitle}</CardTitle>
          <CardDescription>계정으로 로그인하세요.</CardDescription>
        </CardHeader>
        <CardContent>
          <form className="grid gap-4" onSubmit={handleSubmit(onSubmit)} noValidate>
            <FormField label="아이디" htmlFor="loginId" error={errors.loginId?.message}>
              <Input id="loginId" autoComplete="username" autoFocus aria-invalid={!!errors.loginId} {...register('loginId')} />
            </FormField>
            <FormField label="비밀번호" htmlFor="password" error={errors.password?.message}>
              <Input
                id="password"
                type="password"
                autoComplete="current-password"
                aria-invalid={!!errors.password}
                {...register('password')}
              />
            </FormField>
            {serverError && <p className="text-sm text-destructive">{serverError}</p>}
            <Button type="submit" loading={isSubmitting} className="w-full">
              로그인
            </Button>
            {env.isDev && (
              <p className="text-center text-xs text-muted-foreground">로컬 계정: admin / Admin1234! · user / User1234!</p>
            )}
          </form>
        </CardContent>
      </Card>
    </main>
  )
}
