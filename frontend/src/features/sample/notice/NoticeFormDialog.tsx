import { useEffect } from 'react'
import { Controller, useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { toast } from 'sonner'
import { Button } from '@/shared/ui/button'
import { Checkbox } from '@/shared/ui/checkbox'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/shared/ui/dialog'
import { Input, Textarea } from '@/shared/ui/input'
import { Label } from '@/shared/ui/label'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/shared/ui/select'
import { FormField } from '@/shared/components/FormField'
import { isApiError } from '@/shared/api/types'
import { useCreateNotice, useUpdateNotice } from './api'
import { CATEGORY_LABEL, NOTICE_CATEGORIES, type NoticeDetail } from './types'

/** 폼 검증 규칙은 BE(@NotBlank @Size) 와 맞춘다 */
const schema = z.object({
  title: z.string().trim().min(1, '제목을 입력하세요.').max(200, '200자 이내로 입력하세요.'),
  content: z.string().trim().min(1, '내용을 입력하세요.').max(20000),
  category: z.enum(NOTICE_CATEGORIES),
  pinned: z.boolean(),
})
type FormValues = z.infer<typeof schema>

const EMPTY: FormValues = { title: '', content: '', category: 'GENERAL', pinned: false }

interface Props {
  open: boolean
  onOpenChange: (open: boolean) => void
  /** 있으면 수정 모드 */
  target?: NoticeDetail | null
}

export function NoticeFormDialog({ open, onOpenChange, target }: Props) {
  const isEdit = !!target
  const createMutation = useCreateNotice()
  const updateMutation = useUpdateNotice()

  const {
    register,
    control,
    handleSubmit,
    reset,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({ resolver: zodResolver(schema), defaultValues: EMPTY })

  useEffect(() => {
    if (open) {
      reset(target ? { title: target.title, content: target.content, category: target.category, pinned: target.pinned } : EMPTY)
    }
  }, [open, target, reset])

  const onSubmit = async (values: FormValues) => {
    try {
      if (isEdit) {
        await updateMutation.mutateAsync({ id: target!.id, form: values })
        toast.success('수정되었습니다.')
      } else {
        await createMutation.mutateAsync(values)
        toast.success('등록되었습니다.')
      }
      onOpenChange(false)
    } catch (e) {
      // 서버 필드 검증 오류를 폼 필드에 매핑
      if (isApiError(e) && e.fieldErrors.length > 0) {
        e.fieldErrors.forEach((fe) => setError(fe.field as keyof FormValues, { message: fe.reason }))
      }
      // 그 외 오류 토스트는 QueryClient 전역 onError 가 처리
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-2xl">
        <DialogHeader>
          <DialogTitle>{isEdit ? '공지사항 수정' : '공지사항 등록'}</DialogTitle>
          <DialogDescription>필수 항목(*)을 입력하세요.</DialogDescription>
        </DialogHeader>

        <form id="notice-form" className="grid gap-4" onSubmit={handleSubmit(onSubmit)} noValidate>
          <div className="grid gap-4 sm:grid-cols-[1fr_180px]">
            <FormField label="제목" htmlFor="title" required error={errors.title?.message}>
              <Input id="title" aria-invalid={!!errors.title} {...register('title')} />
            </FormField>
            <FormField label="분류" required error={errors.category?.message}>
              <Controller
                control={control}
                name="category"
                render={({ field }) => (
                  <Select value={field.value} onValueChange={field.onChange}>
                    <SelectTrigger>
                      <SelectValue />
                    </SelectTrigger>
                    <SelectContent>
                      {NOTICE_CATEGORIES.map((c) => (
                        <SelectItem key={c} value={c}>
                          {CATEGORY_LABEL[c]}
                        </SelectItem>
                      ))}
                    </SelectContent>
                  </Select>
                )}
              />
            </FormField>
          </div>
          <FormField label="내용" htmlFor="content" required error={errors.content?.message}>
            <Textarea id="content" rows={10} aria-invalid={!!errors.content} {...register('content')} />
          </FormField>
          <Controller
            control={control}
            name="pinned"
            render={({ field }) => (
              <Label className="font-normal">
                <Checkbox checked={field.value} onCheckedChange={(v) => field.onChange(v === true)} />
                상단 고정
              </Label>
            )}
          />
        </form>

        <DialogFooter>
          <Button variant="outline" onClick={() => onOpenChange(false)}>
            취소
          </Button>
          <Button type="submit" form="notice-form" loading={isSubmitting}>
            {isEdit ? '저장' : '등록'}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
