import { useEffect, useMemo } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { toast } from 'sonner'
import { Button } from '@/shared/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/shared/ui/dialog'
import { Input } from '@/shared/ui/input'
import { FormField } from '@/shared/components/FormField'
import { isApiError } from '@/shared/api/types'
import { useRunBatch } from './api'
import { formatParams } from './format'
import { buildParamSchema, initialValues } from './paramSchema'
import { RESERVED_PARAMS, type BatchJobInfo, type BatchParamType } from './types'

const INPUT_TYPE: Record<BatchParamType, string> = { LONG: 'number', DATE: 'date', STRING: 'text' }

interface Props {
  /** 실행할 배치 (null 이면 닫힘) */
  job: BatchJobInfo | null
  /** "같은 값으로 다시 실행" 의 이전 실행 값 (선언된 이름만 쓴다) */
  initial?: Record<string, string>
  onOpenChange: (open: boolean) => void
  /** 실행 요청이 받아들여진 뒤 (화면이 이력을 잠깐 촘촘히 다시 읽게) */
  onStarted?: () => void
}

/** 배치 실행 폼 - 배치가 선언한 입력값으로 만든다. 실행은 비동기 (결과는 이력에서 확인) */
export function BatchRunDialog({ job, initial, onOpenChange, onStarted }: Props) {
  const params = useMemo(() => job?.parameters ?? [], [job])
  const schema = useMemo(() => buildParamSchema(params), [params])
  /**
   * 입력값을 선언하지 않은 배치(parameters() 직접 구현)는 폼이 없으므로, 다시 실행할 때 이전 값을 그대로 보낸다
   * (그 배치가 직접 해석한다). 예약 값은 뺀다.
   */
  const passthrough = useMemo(
    () =>
      params.length === 0 && initial
        ? Object.fromEntries(Object.entries(initial).filter(([k]) => !RESERVED_PARAMS.includes(k)))
        : {},
    [params, initial],
  )
  const runMutation = useRunBatch()
  const {
    register,
    handleSubmit,
    reset,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<Record<string, string>>({ resolver: zodResolver(schema), defaultValues: initialValues(params, initial) })

  useEffect(() => {
    if (job) reset(initialValues(params, initial))
  }, [job, params, initial, reset])

  const onSubmit = async (values: Record<string, string>) => {
    if (!job) return
    try {
      await runMutation.mutateAsync({ name: job.name, values: params.length === 0 ? passthrough : values })
      onStarted?.()
      toast.success('배치를 실행했습니다. 결과는 실행 이력에서 확인하세요.')
      onOpenChange(false)
    } catch (e) {
      if (isApiError(e)) {
        e.fieldErrors.forEach((fe) => setError(fe.field, { message: fe.reason }))
      }
    }
  }

  return (
    <Dialog open={job != null} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-lg">
        <DialogHeader>
          <DialogTitle>{job?.label} 실행</DialogTitle>
          <DialogDescription>{job?.description || `${job?.name ?? ''} 배치를 실행합니다.`}</DialogDescription>
        </DialogHeader>

        <form id="batch-run-form" className="grid gap-4" onSubmit={handleSubmit(onSubmit)} noValidate>
          {params.length === 0 && (
            <p className="text-sm text-muted-foreground">
              {Object.keys(passthrough).length > 0
                ? `이전 실행 값으로 실행합니다: ${formatParams(passthrough)}`
                : '입력값 없이 실행합니다.'}
            </p>
          )}
          {params.map((p) => {
            const id = `batch-param-${p.name}`
            const error = errors[p.name]?.message
            return (
              <FormField key={p.name} label={p.label} htmlFor={id} required={p.required} error={error}>
                <Input
                  id={id}
                  type={INPUT_TYPE[p.type]}
                  min={p.min ?? undefined}
                  max={p.max ?? undefined}
                  aria-invalid={!!error}
                  aria-describedby={p.description ? `${id}-desc` : undefined}
                  {...register(p.name)}
                />
                {p.description && (
                  <p id={`${id}-desc`} className="text-xs text-muted-foreground">
                    {p.description}
                  </p>
                )}
              </FormField>
            )
          })}
        </form>

        <DialogFooter>
          <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
            취소
          </Button>
          <Button type="submit" form="batch-run-form" disabled={isSubmitting}>
            실행
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
