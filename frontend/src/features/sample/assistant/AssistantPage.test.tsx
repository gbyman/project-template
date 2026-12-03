import { screen, waitFor } from '@testing-library/react'
import { http as mock } from 'msw'
import { beforeEach, describe, expect, it } from 'vitest'
import { useAuthStore } from '@/features/auth/authStore'
import { renderWithProviders, testUser } from '@/test/render'
import { fail, server } from '@/test/server'
import { controlledSse, sseEvent, sseResponse } from '@/test/sse'
import AssistantPage from './AssistantPage'

const PATH = '/api/assistant/chat'
const answer = () => screen.getByRole('region', { name: '답변' })

async function ask(user: ReturnType<typeof renderWithProviders>['user'], prompt: string) {
  await user.type(screen.getByLabelText(/질문/), prompt)
  await user.click(screen.getByRole('button', { name: '전송' }))
}

describe('AssistantPage', () => {
  beforeEach(() => useAuthStore.getState().setSession('token', testUser))

  it('shows the answer as it arrives and swaps 전송/중지 buttons', async () => {
    const sse = controlledSse()
    let body: unknown
    server.use(
      mock.post(PATH, async ({ request }) => {
        body = await request.json()
        return sse.response()
      }),
    )
    const { user } = renderWithProviders(<AssistantPage />)

    await ask(user, '  휴가 신청 방법  ')
    expect(await screen.findByRole('button', { name: '중지' })).toBeInTheDocument()

    sse.push(sseEvent('delta', { text: '먼저 ' }))
    await waitFor(() => expect(answer()).toHaveTextContent('먼저'))

    sse.push(sseEvent('delta', { text: '결재를 올리세요.' }) + sseEvent('done', {}))
    expect(await screen.findByRole('button', { name: '전송' })).toBeInTheDocument()
    expect(answer()).toHaveTextContent('먼저 결재를 올리세요.')
    expect(body).toEqual({ prompt: '휴가 신청 방법' })
  })

  it('stops generating on 중지 and keeps the partial answer', async () => {
    const sse = controlledSse()
    let aborted = false
    server.use(
      mock.post(PATH, ({ request }) => {
        request.signal.addEventListener('abort', () => {
          aborted = true
        })
        return sse.response()
      }),
    )
    const { user } = renderWithProviders(<AssistantPage />)
    await ask(user, '질문')
    sse.push(sseEvent('delta', { text: '부분 답변' }))
    await waitFor(() => expect(answer()).toHaveTextContent('부분 답변'))

    await user.click(screen.getByRole('button', { name: '중지' }))

    expect(screen.getByText('답변 생성을 중지했습니다.')).toBeInTheDocument()
    expect(answer()).toHaveTextContent('부분 답변')
    expect(screen.getByRole('button', { name: '전송' })).toBeInTheDocument()
    await waitFor(() => expect(aborted).toBe(true))
  })

  it('shows the error with its inquiry code below the partial answer', async () => {
    server.use(
      mock.post(PATH, () =>
        sseResponse([
          sseEvent('delta', { text: '부분' }),
          sseEvent('error', {
            code: 'C999',
            message: '일시적인 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.',
            traceId: 'err-1',
          }),
        ]),
      ),
    )
    const { user } = renderWithProviders(<AssistantPage />)

    await ask(user, '질문')

    expect(await screen.findByRole('alert')).toHaveTextContent(
      '일시적인 오류가 발생했습니다. 잠시 후 다시 시도해 주세요. (문의코드: err-1)',
    )
    expect(answer()).toHaveTextContent('부분')
  })

  it('validates a blank prompt on the client without calling the API', async () => {
    const { user } = renderWithProviders(<AssistantPage />)

    await ask(user, '   ')

    expect(await screen.findByText('질문을 입력하세요.')).toBeInTheDocument()
    // 핸들러를 등록하지 않았으므로 요청이 나갔다면 onUnhandledFrame: 'error' 로 실패한다
  })

  it('limits the prompt to 4000 characters (mirrors BE @Size)', async () => {
    const { user } = renderWithProviders(<AssistantPage />)
    await user.click(screen.getByLabelText(/질문/))
    await user.paste('가'.repeat(4001))
    await user.click(screen.getByRole('button', { name: '전송' }))

    expect(await screen.findByText('4000자 이내로 입력하세요.')).toBeInTheDocument()
  })

  it('maps server field errors onto the prompt field', async () => {
    server.use(
      mock.post(PATH, () =>
        fail(400, 'C001', '입력값이 올바르지 않습니다.', [{ field: 'prompt', reason: '금지어가 포함되어 있습니다.' }]),
      ),
    )
    const { user } = renderWithProviders(<AssistantPage />)

    await ask(user, '질문')

    expect(await screen.findByText('금지어가 포함되어 있습니다.')).toBeInTheDocument()
    expect(screen.getByLabelText(/질문/)).toHaveAttribute('aria-invalid', 'true')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('shows the error message when field errors are for fields other than prompt', async () => {
    server.use(
      mock.post(PATH, () =>
        fail(400, 'C001', '입력값이 올바르지 않습니다.', [{ field: 'model', reason: '지원하지 않는 모델입니다.' }]),
      ),
    )
    const { user } = renderWithProviders(<AssistantPage />)

    await ask(user, '질문')

    expect(await screen.findByRole('alert')).toHaveTextContent('입력값이 올바르지 않습니다. (문의코드: err-trace)')
    expect(screen.getByLabelText(/질문/)).not.toHaveAttribute('aria-invalid', 'true')
  })
})
