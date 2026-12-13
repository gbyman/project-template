import type { ColumnDef } from '@tanstack/react-table'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/types'
import { DataTable, type DataTableProps } from './DataTable'
import { DataTablePagination } from './DataTablePagination'

interface Row {
  id: number
  title: string
}

const columns: ColumnDef<Row, unknown>[] = [
  { accessorKey: 'id', header: '번호', enableSorting: false },
  { accessorKey: 'title', header: '제목' },
]

const rows: Row[] = [
  { id: 1, title: '첫 번째' },
  { id: 2, title: '두 번째' },
]

function renderTable(props: Partial<DataTableProps<Row>> = {}) {
  const handlers = { onPageChange: vi.fn(), onSortingChange: vi.fn(), onRowClick: vi.fn() }
  render(<DataTable columns={columns} data={rows} totalElements={2} pageIndex={0} pageSize={10} {...handlers} {...props} />)
  return { user: userEvent.setup(), ...handlers }
}

const bodyRows = () => within(screen.getAllByRole('rowgroup')[1]).queryAllByRole('row')

describe('DataTable load error and page clamp', () => {
  it('shows the load error instead of the empty message', () => {
    renderTable({ data: [], totalElements: 0, error: new ApiError({ status: 500, code: 'C999', message: '서버 오류입니다.' }) })
    expect(screen.getByRole('alert')).toHaveTextContent('서버 오류입니다.')
    expect(screen.queryByText('조회된 데이터가 없습니다.')).not.toBeInTheDocument()
  })

  it('moves to the last page when the current page no longer exists', () => {
    // 2페이지의 마지막 한 건을 지운 뒤: 전체 20건 · 20건씩 → 1페이지뿐
    const { onPageChange } = renderTable({ data: [], totalElements: 20, pageIndex: 1, pageSize: 20 })
    expect(onPageChange).toHaveBeenCalledWith(0)
  })

  it('does not move while loading, on error, or when nothing matches', () => {
    const a = renderTable({ data: [], totalElements: 20, pageIndex: 1, pageSize: 20, loading: true })
    expect(a.onPageChange).not.toHaveBeenCalled()
    const b = renderTable({ data: [], totalElements: 20, pageIndex: 1, pageSize: 20, error: new Error('x') })
    expect(b.onPageChange).not.toHaveBeenCalled()
    const c = renderTable({ data: [], totalElements: 0, pageIndex: 3, pageSize: 20 })
    expect(c.onPageChange).not.toHaveBeenCalled()
  })
})

describe('DataTable', () => {
  it('renders rows and handles row click', async () => {
    const { user, onRowClick } = renderTable()
    expect(bodyRows()).toHaveLength(2)

    await user.click(screen.getByText('두 번째'))
    expect(onRowClick).toHaveBeenCalledWith(rows[1])
  })

  it('shows the empty message', () => {
    renderTable({ data: [], totalElements: 0, emptyMessage: '공지사항이 없습니다.' })
    expect(screen.getByText('공지사항이 없습니다.')).toBeInTheDocument()
  })

  it('shows skeleton rows on first load', () => {
    renderTable({ data: [], loading: true })
    expect(bodyRows()).toHaveLength(8)
    expect(screen.queryByText('조회된 데이터가 없습니다.')).not.toBeInTheDocument()
  })

  it('keeps existing rows visible while refetching', () => {
    renderTable({ data: rows, loading: true })
    expect(bodyRows()).toHaveLength(2)
    expect(screen.getByText('첫 번째')).toBeInTheDocument()
    expect(screen.getByText('두 번째')).toBeInTheDocument()
  })

  it('emits server sort state only for sortable columns', async () => {
    const { user, onSortingChange } = renderTable()

    expect(within(screen.getAllByRole('columnheader')[0]).queryByRole('button')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '제목' }))
    expect(onSortingChange).toHaveBeenCalledWith([{ id: 'title', desc: false }])
  })

  it('toggles back to ascending instead of removing the sort when sorted descending', async () => {
    const { user, onSortingChange } = renderTable({ sorting: [{ id: 'title', desc: true }] })
    await user.click(screen.getByRole('button', { name: /제목/ }))
    expect(onSortingChange).toHaveBeenCalledWith([{ id: 'title', desc: false }])
  })

  it('toggles to descending when already sorted ascending', async () => {
    const { user, onSortingChange } = renderTable({ sorting: [{ id: 'title', desc: false }] })
    await user.click(screen.getByRole('button', { name: '제목' }))
    expect(onSortingChange).toHaveBeenCalledWith([{ id: 'title', desc: true }])
  })
})

describe('DataTablePagination', () => {
  function renderPagination(pageIndex: number, pageCount: number, totalElements = pageCount * 10) {
    const onPageChange = vi.fn()
    render(
      <DataTablePagination
        pageIndex={pageIndex}
        pageSize={10}
        pageCount={pageCount}
        totalElements={totalElements}
        onPageChange={onPageChange}
      />,
    )
    const pageButtons = () =>
      screen
        .getAllByRole('button')
        .map((b) => b.textContent)
        .filter((t) => /^\d+$/.test(t ?? ''))
    return { user: userEvent.setup(), onPageChange, pageButtons }
  }

  it('shows the 10-page block containing the current page', () => {
    const { pageButtons } = renderPagination(12, 25)
    expect(pageButtons()).toEqual(['11', '12', '13', '14', '15', '16', '17', '18', '19', '20'])
  })

  it('truncates the last block to the page count', () => {
    const { pageButtons } = renderPagination(21, 25)
    expect(pageButtons()).toEqual(['21', '22', '23', '24', '25'])
  })

  it('disables prev buttons on the first page and next buttons on the last', () => {
    renderPagination(0, 1)
    for (const name of ['첫 페이지', '이전 페이지', '다음 페이지', '마지막 페이지']) {
      expect(screen.getByRole('button', { name })).toBeDisabled()
    }
  })

  it('navigates with arrows and page numbers', async () => {
    const { user, onPageChange } = renderPagination(12, 25)
    await user.click(screen.getByRole('button', { name: '다음 페이지' }))
    await user.click(screen.getByRole('button', { name: '마지막 페이지' }))
    await user.click(screen.getByRole('button', { name: '첫 페이지' }))
    await user.click(screen.getByRole('button', { name: '15페이지' }))
    expect(onPageChange.mock.calls.flat()).toEqual([13, 24, 0, 14])
  })

  it('formats the total count', () => {
    renderPagination(0, 124, 1234)
    expect(screen.getByText('1,234')).toBeInTheDocument()
  })
})

describe('DataTable accessibility', () => {
  it('marks the current page and names the page buttons', () => {
    renderTable({ totalElements: 35, pageIndex: 1, pageSize: 10 })
    expect(screen.getByRole('button', { name: '2페이지' })).toHaveAttribute('aria-current', 'page')
    expect(screen.getByRole('button', { name: '1페이지' })).not.toHaveAttribute('aria-current')
  })

  it('opens a clickable row with the keyboard', async () => {
    const { user, onRowClick } = renderTable()
    const second = bodyRows()[1]
    second.focus()
    expect(second).toHaveFocus()
    await user.keyboard('{Enter}')
    expect(onRowClick).toHaveBeenCalledWith(rows[1])
  })
})

describe('DataTable page size select', () => {
  it('names the page-size picker', () => {
    renderTable({ onPageSizeChange: vi.fn() })
    expect(screen.getByRole('combobox', { name: '페이지당 행 수' })).toBeInTheDocument()
  })
})
