import { useState } from 'react'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import type { UploadedFile } from '@/shared/lib/upload'
import { ok, server } from '@/test/server'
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
})
