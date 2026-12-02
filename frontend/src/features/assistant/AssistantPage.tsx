import { useEffect } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Send, Square } from 'lucide-react'
import { PageHeader } from '@/shared/components/PageHeader'
import { FormField } from '@/shared/components/FormField'
import { Button } from '@/shared/ui/button'
import { Card, CardContent } from '@/shared/ui/card'
import { Textarea } from '@/shared/ui/input'
import { useSseStream } from '@/shared/hooks/useSseStream'

const CHAT_PATH = '/api/assistant/chat'

/** BE ChatRequest(@NotBlank @Size(max = 4000)) 와 같은 규칙 */
const schema = z.object({
  prompt: z.string().trim().min(1, '질문을 입력하세요.').max(4000, '4000자 이내로 입력하세요.'),
})
type FormValues = z.infer<typeof schema>

/** [샘플] 스트림 응답(SSE) 화면: 답변이 만들어지는 대로 표시, 중지 가능 */
export default function AssistantPage() {
  const { text, status, error, start, stop } = useSseStream()
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors },
  } = useForm<FormValues>({ resolver: zodResolver(schema), defaultValues: { prompt: '' } })
  const streaming = status === 'streaming'
  // 서버 필드 검증 오류(시작 전 400) 중 폼 필드에 표시할 것. 그 외 에러는 아래 알림으로
  const promptErrors = error?.fieldErrors.filter((fe) => fe.field === 'prompt') ?? []

  useEffect(() => {
    error?.fieldErrors
      .filter((fe) => fe.field === 'prompt')
      .forEach((fe) => setError('prompt', { message: fe.reason }))
  }, [error, setError])

  const onSubmit = (values: FormValues) => {
    void start(CHAT_PATH, { prompt: values.prompt })
  }

  return (
    <div className="mx-auto max-w-3xl">
      <PageHeader
        title="AI 어시스턴트"
        description="답변이 만들어지는 대로 보여주는 스트림 응답(SSE) 샘플입니다. 답변은 가짜 생성기가 만듭니다."
      />
      <Card>
        <CardContent className="grid gap-4 pt-6">
          <form onSubmit={handleSubmit(onSubmit)} className="grid gap-3">
            <FormField label="질문" htmlFor="prompt" error={errors.prompt?.message} required>
              <Textarea
                id="prompt"
                rows={4}
                placeholder="무엇이든 물어보세요."
                aria-invalid={!!errors.prompt}
                {...register('prompt')}
              />
            </FormField>
            <div className="flex justify-end">
              {streaming ? (
                <Button type="button" variant="outline" onClick={stop}>
                  <Square /> 중지
                </Button>
              ) : (
                <Button type="submit">
                  <Send /> 전송
                </Button>
              )}
            </div>
          </form>

          <section aria-label="답변" aria-busy={streaming} className="min-h-32 rounded-md border bg-muted/40 p-4 text-sm">
            {status === 'idle' ? (
              <p className="text-muted-foreground">질문을 입력하고 전송하면 답변이 여기에 표시됩니다.</p>
            ) : (
              <p className="leading-relaxed whitespace-pre-wrap">
                {text}
                {streaming && (
                  <span aria-hidden className="ml-0.5 inline-block h-4 w-1.5 animate-pulse bg-foreground align-text-bottom" />
                )}
              </p>
            )}
            {status === 'stopped' && <p className="mt-3 text-xs text-muted-foreground">답변 생성을 중지했습니다.</p>}
            {error && promptErrors.length === 0 && (
              <p role="alert" className="mt-3 text-sm text-destructive">
                {error.displayMessage}
              </p>
            )}
          </section>
        </CardContent>
      </Card>
    </div>
  )
}
