import { useState } from 'react'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, delay } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import type { UploadedFile } from '@/shared/lib/upload'
import { fail, ok, server } from '@/test/server'
import { FileUploadField } from './FileUploadField'

function Harness({ multiple = false, maxFiles }: { multiple?: boolean; maxFiles?: number }) {
  const [files, setFiles] = useState<UploadedFile[]>([])
  return <FileUploadField value={files} onChange={setFiles} multiple={multiple} maxFiles={maxFiles} />
}

describe('FileUploadField', () => {
  it('uploads a valid file and allows removing it', async () => {
    const user = userEvent.setup()
    server.use(
      http.post('/api/files', () => ok({ id: 10, originalName: 'doc.pdf', sizeBytes: 1024 })),
    )

    render(<Harness />)
    const input = screen.getByLabelText('파일 선택')
    const file = new File(['%PDF-1.4'], 'doc.pdf', { type: 'application/pdf' })
    await user.upload(input, file)

    expect(await screen.findByText('doc.pdf')).toBeInTheDocument()
    expect(screen.getByText('1 KB')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'doc.pdf 삭제' }))
    expect(screen.queryByText('doc.pdf')).not.toBeInTheDocument()
  })

  it('blocks disallowed extensions before calling the server', async () => {
    const postSpy = vi.fn(() => ok({ id: 1, originalName: 'x.exe', sizeBytes: 4 }))
    server.use(http.post('/api/files', postSpy))

    render(<Harness />)
    const input = screen.getByLabelText('파일 선택')
    const badFile = new File(['MZ'], 'malware.exe', { type: 'application/octet-stream' })
    fireEvent.change(input, { target: { files: [badFile] } })

    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('허용되지 않는 파일 형식'))
    expect(postSpy).not.toHaveBeenCalled()
  })

  /** 여러 파일 중 하나가 실패해도 이미 올라간 파일은 목록에 남는다 (다시 올리면 중복이 된다) */
  it('keeps files uploaded before a later file fails', async () => {
    const user = userEvent.setup()
    let n = 0
    server.use(
      http.post('/api/files', () => {
        n++
        return n === 1 ? ok({ id: 1, originalName: 'a.pdf', sizeBytes: 10 }) : fail(500, 'C999', '저장 실패')
      }),
    )
    render(<Harness multiple />)
    await user.upload(screen.getByLabelText('파일 선택'), [
      new File(['%PDF'], 'a.pdf', { type: 'application/pdf' }),
      new File(['%PDF'], 'b.pdf', { type: 'application/pdf' }),
    ])

    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(screen.getByText('a.pdf')).toBeInTheDocument()
  })

  /** 업로드 중에 기존 첨부를 지우면, 업로드가 끝나도 지운 첨부가 되살아나지 않는다 */
  it('does not restore a file removed while another upload is in progress', async () => {
    const user = userEvent.setup()
    let n = 0
    server.use(
      http.post('/api/files', async () => {
        n++
        if (n === 2) await delay(100)
        return ok({ id: n, originalName: n === 1 ? 'old.pdf' : 'new.pdf', sizeBytes: 10 })
      }),
    )
    render(<Harness multiple />)
    const input = screen.getByLabelText('파일 선택')
    await user.upload(input, new File(['%PDF'], 'old.pdf', { type: 'application/pdf' }))
    expect(await screen.findByText('old.pdf')).toBeInTheDocument()

    await user.upload(input, new File(['%PDF'], 'new.pdf', { type: 'application/pdf' }))
    await user.click(screen.getByRole('button', { name: 'old.pdf 삭제' }))

    expect(await screen.findByText('new.pdf')).toBeInTheDocument()
    expect(screen.queryByText('old.pdf')).not.toBeInTheDocument()
  })

  it('ignores a drop while an upload is in progress', async () => {
    const postSpy = vi.fn(async () => {
      await delay(50)
      return ok({ id: 1, originalName: 'a.pdf', sizeBytes: 10 })
    })
    server.use(http.post('/api/files', postSpy))
    render(<Harness multiple />)
    const dropzone = screen.getByText(/끌어다 놓거나/).parentElement as HTMLElement
    const drop = (name: string) =>
      fireEvent.drop(dropzone, { dataTransfer: { files: [new File(['%PDF'], name, { type: 'application/pdf' })] } })

    drop('a.pdf')
    drop('b.pdf')

    expect(await screen.findByText('a.pdf')).toBeInTheDocument()
    expect(postSpy).toHaveBeenCalledTimes(1)
  })

  it('tells the user which files were left out by the file limit', async () => {
    server.use(http.post('/api/files', () => ok({ id: 1, originalName: 'a.pdf', sizeBytes: 10 })))
    render(<Harness multiple maxFiles={1} />)
    fireEvent.change(screen.getByLabelText('파일 선택'), {
      target: {
        files: [
          new File(['%PDF'], 'a.pdf', { type: 'application/pdf' }),
          new File(['%PDF'], 'b.pdf', { type: 'application/pdf' }),
        ],
      },
    })

    expect(await screen.findByRole('alert')).toHaveTextContent('최대 1개')
    expect(await screen.findByText('a.pdf')).toBeInTheDocument()
  })

  /** 검증에 걸린 파일을 고친 뒤 같은 이름으로 다시 고르면 change 이벤트가 나야 한다 */
  it('clears the input after a validation error so the same file can be chosen again', async () => {
    render(<Harness />)
    const input = screen.getByLabelText('파일 선택') as HTMLInputElement
    const user = userEvent.setup({ applyAccept: false })
    await user.upload(input, new File(['MZ'], 'bad.exe', { type: 'application/octet-stream' }))

    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(input.value).toBe('')
  })
})
