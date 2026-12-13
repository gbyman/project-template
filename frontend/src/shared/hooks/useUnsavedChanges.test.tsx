import { useState } from 'react'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, Link } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { describe, expect, it } from 'vitest'
import { UnsavedChangesDialog } from '@/shared/components/UnsavedChangesDialog'
import { useUnsavedChanges } from './useUnsavedChanges'

function EditorPage() {
  const [text, setText] = useState('')
  const guard = useUnsavedChanges(text.length > 0)

  return (
    <div>
      <h1>편집 화면</h1>
      <input aria-label="제목" value={text} onChange={(e) => setText(e.target.value)} />
      <Link to="/other">다른 화면</Link>
      <UnsavedChangesDialog blocked={guard.blocked} onProceed={guard.proceed} onCancel={guard.reset} />
    </div>
  )
}

function renderEditor() {
  const router = createMemoryRouter(
    [
      { path: '/edit', element: <EditorPage /> },
      { path: '/other', element: <h1>다른 화면 도착</h1> },
    ],
    { initialEntries: ['/edit'] },
  )
  return { user: userEvent.setup(), ...render(<RouterProvider router={router} />) }
}

describe('useUnsavedChanges + UnsavedChangesDialog', () => {
  it('allows navigation when form is clean', async () => {
    const { user } = renderEditor()
    await user.click(screen.getByRole('link', { name: '다른 화면' }))
    expect(screen.getByText('다른 화면 도착')).toBeInTheDocument()
  })

  it('blocks navigation when dirty, supports cancel and proceed', async () => {
    const { user } = renderEditor()
    await user.type(screen.getByLabelText('제목'), '작성 중')

    await user.click(screen.getByRole('link', { name: '다른 화면' }))
    expect(screen.getByText('저장하지 않은 변경사항이 있습니다')).toBeInTheDocument()

    // 계속 작성 선택 → 현재 화면 유지
    await user.click(screen.getByRole('button', { name: '계속 작성' }))
    expect(screen.getByText('편집 화면')).toBeInTheDocument()
    expect(screen.queryByText('다른 화면 도착')).not.toBeInTheDocument()

    // 다시 이동 후 나가기 선택 → 이동 완료
    await user.click(screen.getByRole('link', { name: '다른 화면' }))
    await user.click(screen.getByRole('button', { name: '나가기' }))
    expect(screen.getByText('다른 화면 도착')).toBeInTheDocument()
  })

  it('prevents beforeunload only while dirty', async () => {
    const { user } = renderEditor()

    const cleanEvent = new Event('beforeunload', { cancelable: true })
    window.dispatchEvent(cleanEvent)
    expect(cleanEvent.defaultPrevented).toBe(false)

    await user.type(screen.getByLabelText('제목'), '변경됨')
    const dirtyEvent = new Event('beforeunload', { cancelable: true })
    window.dispatchEvent(dirtyEvent)
    expect(dirtyEvent.defaultPrevented).toBe(true)
  })
})
