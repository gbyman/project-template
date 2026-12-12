import { screen, waitFor } from '@testing-library/react'
import { http } from 'msw'
import { toast } from 'sonner'
import { describe, expect, it, vi } from 'vitest'
import { renderWithProviders } from '@/test/render'
import { fail, ok, server } from '@/test/server'
import { NoticeFormDialog } from './NoticeFormDialog'
import type { NoticeDetail } from './types'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

const existing: NoticeDetail = {
  id: 7,
  title: '기존 제목',
  content: '기존 내용',
  category: 'SYSTEM',
  pinned: true,
  viewCount: 3,
  createdBy: 'admin',
  createdAt: '2026-01-01T09:00:00',
  updatedBy: 'admin',
  updatedAt: '2026-01-01T09:00:00',
}

function renderDialog(target?: NoticeDetail) {
  const onOpenChange = vi.fn()
  const utils = renderWithProviders(<NoticeFormDialog open onOpenChange={onOpenChange} target={target} />)
  return { ...utils, onOpenChange }
}

describe('NoticeFormDialog', () => {
  it('validates required fields on the client (mirrors BE @NotBlank)', async () => {
    const { user, onOpenChange } = renderDialog()
    await user.type(screen.getByLabelText(/제목/), '   ') // 공백만 입력 → trim 후 빈 값
    await user.click(screen.getByRole('button', { name: '등록' }))

    expect(await screen.findByText('제목을 입력하세요.')).toBeInTheDocument()
    expect(screen.getByText('내용을 입력하세요.')).toBeInTheDocument()
    expect(onOpenChange).not.toHaveBeenCalled()
  })

  it('limits title to 200 characters', async () => {
    const { user } = renderDialog()
    await user.click(screen.getByLabelText(/제목/))
    await user.paste('가'.repeat(201))
    await user.type(screen.getByLabelText(/내용/), '본문')
    await user.click(screen.getByRole('button', { name: '등록' }))

    expect(await screen.findByText('200자 이내로 입력하세요.')).toBeInTheDocument()
  })

  it('creates a notice and closes', async () => {
    let body: unknown
    server.use(
      http.post('/api/notices', async ({ request }) => {
        body = await request.json()
        return ok(1)
      }),
    )
    const { user, onOpenChange } = renderDialog()

    await user.type(screen.getByLabelText(/제목/), '  점검 안내  ')
    await user.type(screen.getByLabelText(/내용/), '오늘 밤 점검합니다.')
    await user.click(screen.getByRole('checkbox'))
    await user.click(screen.getByRole('button', { name: '등록' }))

    await waitFor(() => expect(onOpenChange).toHaveBeenCalledWith(false))
    expect(body).toEqual({ title: '점검 안내', content: '오늘 밤 점검합니다.', category: 'GENERAL', pinned: true })
    expect(toast.success).toHaveBeenCalledWith('등록되었습니다.')
  })

  it('maps server field errors onto the form', async () => {
    server.use(
      http.post('/api/notices', () =>
        fail(400, 'C001', '입력값이 올바르지 않습니다.', [{ field: 'title', reason: '이미 사용 중인 제목입니다.' }]),
      ),
    )
    const { user, onOpenChange } = renderDialog()

    await user.type(screen.getByLabelText(/제목/), '중복 제목')
    await user.type(screen.getByLabelText(/내용/), '내용')
    await user.click(screen.getByRole('button', { name: '등록' }))

    expect(await screen.findByText('이미 사용 중인 제목입니다.')).toBeInTheDocument()
    expect(screen.getByLabelText(/제목/)).toHaveAttribute('aria-invalid', 'true')
    expect(onOpenChange).not.toHaveBeenCalled()
  })

  it('prefills and updates in edit mode', async () => {
    let body: unknown
    server.use(
      http.put('/api/notices/7', async ({ request }) => {
        body = await request.json()
        return ok(null)
      }),
    )
    const { user, onOpenChange } = renderDialog(existing)

    expect(screen.getByRole('heading', { name: '공지사항 수정' })).toBeInTheDocument()
    const title = screen.getByLabelText(/제목/)
    expect(title).toHaveValue('기존 제목')

    await user.clear(title)
    await user.type(title, '수정된 제목')
    await user.click(screen.getByRole('button', { name: '저장' }))

    await waitFor(() => expect(onOpenChange).toHaveBeenCalledWith(false))
    expect(body).toEqual({ title: '수정된 제목', content: '기존 내용', category: 'SYSTEM', pinned: true })
    expect(toast.success).toHaveBeenCalledWith('수정되었습니다.')
  })

  it('names the category select', () => {
    renderDialog()
    expect(screen.getByRole('combobox', { name: '분류' })).toBeInTheDocument()
  })
})
