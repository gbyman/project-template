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

  /** 가져오는 중에는 닫을 수 없다 - 닫았다 다시 열면 늦게 온 결과가 새 화면에 섞인다 */
  it('cannot be closed while an import is running', async () => {
    const user = userEvent.setup()
    const onOpenChange = vi.fn()
    let finish: (v: { importedCount: number; errors: [] }) => void = () => {}
    const onImport = vi.fn(() => new Promise<{ importedCount: number; errors: [] }>((resolve) => (finish = resolve)))
    render(<ExcelImportDialog open onOpenChange={onOpenChange} onImport={onImport} />)

    await user.upload(
      screen.getByLabelText('엑셀 파일 선택'),
      new File(['x'], 'a.xlsx', { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }),
    )
    await user.click(screen.getByRole('button', { name: '업로드' }))
    await user.keyboard('{Escape}')
    expect(onOpenChange).not.toHaveBeenCalledWith(false)

    finish({ importedCount: 1, errors: [] })
    expect(await screen.findByText('1건의 데이터를 정상적으로 업로드했습니다.')).toBeInTheDocument()
    await user.keyboard('{Escape}')
    expect(onOpenChange).toHaveBeenCalledWith(false)
  })
})
