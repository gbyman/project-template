import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { ExcelImportDialog } from './ExcelImportDialog'

describe('ExcelImportDialog', () => {
  it('downloads template and displays success summary after import', async () => {
    const user = userEvent.setup()
    const onDownloadTemplate = vi.fn()
    const onImport = vi.fn().mockResolvedValue({ importedCount: 15, errors: [] })

    render(
      <ExcelImportDialog
        open
        onOpenChange={() => {}}
        onDownloadTemplate={onDownloadTemplate}
        onImport={onImport}
      />,
    )

    await user.click(screen.getByRole('button', { name: /양식 다운로드/ }))
    expect(onDownloadTemplate).toHaveBeenCalledOnce()

    const file = new File(['xlsx-bytes'], 'users.xlsx', {
      type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    })
    await user.upload(screen.getByLabelText('엑셀 파일 선택'), file)
    await user.click(screen.getByRole('button', { name: '업로드' }))

    expect(await screen.findByText('15건의 데이터를 정상적으로 업로드했습니다.')).toBeInTheDocument()
    expect(onImport).toHaveBeenCalledOnce()
    expect(onImport).toHaveBeenCalledWith(file, expect.any(Function))
  })

  it('renders row error table when validation errors are returned', async () => {
    const user = userEvent.setup()
    const onImport = vi.fn().mockResolvedValue({
      importedCount: 0,
      errors: [
        { rowNumber: 2, column: '이메일', message: '이메일 형식이 올바르지 않습니다.' },
        { rowNumber: 5, column: '이름', message: '필수 입력값입니다.' },
      ],
    })

    render(<ExcelImportDialog open onOpenChange={() => {}} onImport={onImport} />)

    const file = new File(['xlsx-bytes'], 'bad.xlsx')
    await user.upload(screen.getByLabelText('엑셀 파일 선택'), file)
    await user.click(screen.getByRole('button', { name: '업로드' }))

    expect(await screen.findByText(/오류 2건이 발견되었습니다/)).toBeInTheDocument()
    expect(screen.getByText('이메일 형식이 올바르지 않습니다.')).toBeInTheDocument()
    expect(screen.getByText('필수 입력값입니다.')).toBeInTheDocument()
  })

  it('rejects non-excel files on the client', async () => {
    const onImport = vi.fn()
    render(<ExcelImportDialog open onOpenChange={() => {}} onImport={onImport} />)

    const bad = new File(['hello'], 'notes.txt', { type: 'text/plain' })
    fireEvent.change(screen.getByLabelText('엑셀 파일 선택'), { target: { files: [bad] } })

    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('허용되지 않는 파일 형식'))
    expect(screen.getByRole('button', { name: '업로드' })).toBeDisabled()
    expect(onImport).not.toHaveBeenCalled()
  })
})
