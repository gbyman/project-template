import { useEffect } from 'react'
import { Controller, useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { toast } from 'sonner'
import { Button } from '@/shared/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/shared/ui/dialog'
import { Input } from '@/shared/ui/input'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/shared/ui/select'
import { FormField } from '@/shared/components/FormField'
import { isApiError } from '@/shared/api/types'
import { passwordSchema, PASSWORD_SAME_AS_LOGIN_ID_MESSAGE } from '@/shared/lib/password'
import { useCreateUser } from './api'
import { LOGIN_ID_MESSAGE, LOGIN_ID_PATTERN, ROLE_LABEL, USER_ROLES } from './types'

/** 검증 규칙은 백엔드 UserCreateRequest 와 맞춘다 */
const schema = z
  .object({
    loginId: z.string().regex(LOGIN_ID_PATTERN, LOGIN_ID_MESSAGE),
    name: z.string().trim().min(1, '이름을 입력하세요.').max(50, '50자 이내로 입력하세요.'),
    email: z.union([z.literal(''), z.email('이메일 형식이 올바르지 않습니다.').max(100)]),
    role: z.enum(USER_ROLES),
    password: passwordSchema,
  })
  .refine((v) => v.password !== v.loginId, { path: ['password'], message: PASSWORD_SAME_AS_LOGIN_ID_MESSAGE })
type FormValues = z.infer<typeof schema>

const EMPTY: FormValues = { loginId: '', name: '', email: '', role: 'USER', password: '' }

interface Props {
  open: boolean
  onOpenChange: (open: boolean) => void
}

/** 사용자 등록 - 초기 비밀번호는 첫 로그인 때 본인이 바꿔야 한다 */
export function UserCreateDialog({ open, onOpenChange }: Props) {
  const createMutation = useCreateUser()
  const {
    register,
    control,
    handleSubmit,
    reset,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({ resolver: zodResolver(schema), defaultValues: EMPTY })

  useEffect(() => {
    if (open) reset(EMPTY)
  }, [open, reset])

  const onSubmit = async (values: FormValues) => {
    try {
      await createMutation.mutateAsync(values)
      toast.success('등록했습니다. 첫 로그인 때 비밀번호를 바꾸도록 안내하세요.')
      onOpenChange(false)
    } catch (e) {
      if (isApiError(e)) {
        e.fieldErrors.forEach((fe) => setError(fe.field as keyof FormValues, { message: fe.reason }))
      }
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-lg">
        <DialogHeader>
          <DialogTitle>사용자 등록</DialogTitle>
          <DialogDescription>초기 비밀번호는 첫 로그인 때 본인이 바꿔야 합니다.</DialogDescription>
        </DialogHeader>

        <form id="user-create-form" className="grid gap-4" onSubmit={handleSubmit(onSubmit)} noValidate>
          <div className="grid gap-4 sm:grid-cols-2">
            <FormField label="아이디" htmlFor="loginId" required error={errors.loginId?.message}>
              <Input id="loginId" autoComplete="off" aria-invalid={!!errors.loginId} {...register('loginId')} />
            </FormField>
            <FormField label="이름" htmlFor="name" required error={errors.name?.message}>
              <Input id="name" aria-invalid={!!errors.name} {...register('name')} />
            </FormField>
            <FormField label="이메일" htmlFor="email" error={errors.email?.message}>
              <Input id="email" type="email" aria-invalid={!!errors.email} {...register('email')} />
            </FormField>
            <FormField label="역할" required error={errors.role?.message}>
              <Controller
                control={control}
                name="role"
                render={({ field }) => (
                  <Select value={field.value} onValueChange={field.onChange}>
                    <SelectTrigger aria-label="역할">
                      <SelectValue />
                    </SelectTrigger>
                    <SelectContent>
                      {USER_ROLES.map((r) => (
                        <SelectItem key={r} value={r}>
                          {ROLE_LABEL[r]}
                        </SelectItem>
                      ))}
                    </SelectContent>
                  </Select>
                )}
              />
            </FormField>
          </div>
          <FormField label="초기 비밀번호" htmlFor="password" required error={errors.password?.message}>
            <Input
              id="password"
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
          <Button type="submit" form="user-create-form" loading={isSubmitting}>
            등록
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
