import { useMemo, useState, type FormEvent } from 'react'
import type { ColumnDef, SortingState } from '@tanstack/react-table'
import { Download, Plus, RotateCcw, Search } from 'lucide-react'
import { toast } from 'sonner'
import { Badge } from '@/shared/ui/badge'
import { Button } from '@/shared/ui/button'
import { Card, CardContent } from '@/shared/ui/card'
import { ConfirmDialog } from '@/shared/ui/alert-dialog'
import { Input } from '@/shared/ui/input'
import { Label } from '@/shared/ui/label'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/shared/ui/select'
import { AccessReasonDialog } from '@/shared/components/AccessReasonDialog'
import { DataTable } from '@/shared/components/data-table/DataTable'
import { PageHeader } from '@/shared/components/PageHeader'
import type { PageParams } from '@/shared/api/types'
import { formatDateTime } from '@/shared/lib/date'
import { useAuthStore } from '@/features/auth/authStore'
import { downloadUserExcel, useChangeUserRole, useDisableUser, useEnableUser, useUnlockUser, useUserList } from './api'
import { ResetPasswordDialog } from './ResetPasswordDialog'
import { UserCreateDialog } from './UserCreateDialog'
import { ROLE_LABEL, USER_ROLES, type UserRole, type UserRow, type UserSearch } from './types'

const ALL = '__ALL__'
const INITIAL_SEARCH: UserSearch = { keyword: '', role: undefined, enabled: undefined }

type ConfirmAction = { kind: 'disable' | 'enable' | 'unlock'; row: UserRow } | { kind: 'role'; row: UserRow; role: UserRole }

const CONFIRM_TEXT: Record<Exclude<ConfirmAction['kind'], 'role'>, { title: string; description: string; done: string }> = {
  disable: {
    title: '사용 중지',
    description: '로그인할 수 없게 되고 로그인 중인 세션이 끊깁니다. (이미 받은 화면 권한은 최대 30분 유지)',
    done: '사용 중지했습니다.',
  },
  enable: { title: '다시 사용', description: '다시 로그인할 수 있게 합니다.', done: '다시 사용하도록 했습니다.' },
  unlock: { title: '잠금 해제', description: '로그인 실패로 잠긴 계정을 지금 풉니다.', done: '잠금을 해제했습니다.' },
}

function confirmText(action: ConfirmAction) {
  if (action.kind === 'role') {
    return {
      title: '권한 변경',
      description: `${action.row.name}(${action.row.loginId})의 역할을 ${ROLE_LABEL[action.role]}로 바꿉니다. 다시 로그인해야 반영됩니다.`,
      done: '권한을 변경했습니다.',
    }
  }
  return CONFIRM_TEXT[action.kind]
}

/** 사용자 관리 (ADMIN) - 목록·검색, 등록, 권한 변경, 비밀번호 초기화, 사용 중지/재사용, 잠금 해제. 권한은 백엔드가 강제 */
export default function UserAdminPage() {
  const me = useAuthStore((s) => s.user)
  const [form, setForm] = useState<UserSearch>(INITIAL_SEARCH)
  const [search, setSearch] = useState<UserSearch>(INITIAL_SEARCH)
  const [pageParams, setPageParams] = useState<PageParams>({ page: 0, size: 20, sort: 'createdAt', direction: 'DESC' })
  const [createOpen, setCreateOpen] = useState(false)
  const [excelOpen, setExcelOpen] = useState(false)
  const [resetTarget, setResetTarget] = useState<string | null>(null)
  const [confirm, setConfirm] = useState<ConfirmAction | null>(null)

  const { data, isFetching } = useUserList(search, pageParams)
  const disableMutation = useDisableUser()
  const enableMutation = useEnableUser()
  const unlockMutation = useUnlockUser()
  const roleMutation = useChangeUserRole()

  const sorting: SortingState = pageParams.sort ? [{ id: pageParams.sort, desc: pageParams.direction === 'DESC' }] : []

  const columns = useMemo<ColumnDef<UserRow, unknown>[]>(
    () => [
      { accessorKey: 'loginId', header: '아이디', meta: { className: 'font-medium' } },
      { accessorKey: 'name', header: '이름' },
      { accessorKey: 'email', header: '이메일', enableSorting: false, cell: ({ getValue }) => getValue() ?? '-' },
      {
        accessorKey: 'role',
        header: '역할',
        enableSorting: false,
        cell: ({ row }) => <Badge variant="secondary">{ROLE_LABEL[row.original.role]}</Badge>,
      },
      {
        id: 'status',
        header: '상태',
        enableSorting: false,
        cell: ({ row }) => {
          const u = row.original
          return (
            <span className="inline-flex flex-wrap gap-1">
              {u.enabled ? <Badge variant="success">사용</Badge> : <Badge variant="destructive">사용 중지</Badge>}
              {u.locked && <Badge variant="destructive">잠김</Badge>}
              {u.passwordChangeRequired && <Badge variant="outline">비밀번호 변경 필요</Badge>}
            </span>
          )
        },
      },
      {
        accessorKey: 'createdAt',
        header: '등록일시',
        meta: { className: 'tabular-nums text-muted-foreground' },
        cell: ({ getValue }) => formatDateTime(getValue() as string),
      },
      {
        id: 'actions',
        header: '',
        enableSorting: false,
        meta: { className: 'text-right', headerClassName: 'text-right' },
        cell: ({ row }) => {
          const u = row.original
          const isMe = u.loginId === me?.loginId
          return (
            <span className="inline-flex justify-end gap-1">
              {u.locked && (
                <Button size="sm" variant="outline" onClick={() => setConfirm({ kind: 'unlock', row: u })}>
                  잠금 해제
                </Button>
              )}
              <Button
                size="sm"
                variant="outline"
                disabled={isMe}
                title={isMe ? '자기 자신의 권한은 바꿀 수 없습니다.' : undefined}
                onClick={() => setConfirm({ kind: 'role', row: u, role: u.role === 'ADMIN' ? 'USER' : 'ADMIN' })}
              >
                {u.role === 'ADMIN' ? '사용자로 변경' : '관리자로 변경'}
              </Button>
              <Button size="sm" variant="outline" onClick={() => setResetTarget(u.loginId)}>
                비밀번호 초기화
              </Button>
              {u.enabled ? (
                <Button
                  size="sm"
                  variant="outline"
                  disabled={isMe}
                  title={isMe ? '자기 자신은 사용 중지할 수 없습니다.' : undefined}
                  onClick={() => setConfirm({ kind: 'disable', row: u })}
                >
                  사용 중지
                </Button>
              ) : (
                <Button size="sm" variant="outline" onClick={() => setConfirm({ kind: 'enable', row: u })}>
                  다시 사용
                </Button>
              )}
            </span>
          )
        },
      },
    ],
    [me?.loginId],
  )

  const onSearch = (e: FormEvent) => {
    e.preventDefault()
    setSearch({ ...form, keyword: form.keyword?.trim() })
    setPageParams((p) => ({ ...p, page: 0 }))
  }

  const onReset = () => {
    setForm(INITIAL_SEARCH)
    setSearch(INITIAL_SEARCH)
    setPageParams((p) => ({ ...p, page: 0 }))
  }

  const onConfirm = async () => {
    if (!confirm) return
    try {
      if (confirm.kind === 'role') {
        await roleMutation.mutateAsync({ loginId: confirm.row.loginId, role: confirm.role })
      } else {
        const mutation = { disable: disableMutation, enable: enableMutation, unlock: unlockMutation }[confirm.kind]
        await mutation.mutateAsync(confirm.row.loginId)
      }
      toast.success(confirmText(confirm).done)
    } catch {
      // 오류 토스트(U002 등)는 QueryClient 전역 onError 가 처리
    }
  }

  return (
    <div>
      <PageHeader
        title="사용자 관리"
        description="관리자가 등록한 사용자는 첫 로그인 때 비밀번호를 바꿔야 합니다."
        actions={
          <div className="flex gap-2">
            <Button variant="outline" onClick={() => setExcelOpen(true)}>
              <Download /> 엑셀
            </Button>
            <Button onClick={() => setCreateOpen(true)}>
              <Plus /> 등록
            </Button>
          </div>
        }
      />

      <Card className="mb-4">
        <CardContent className="pt-5">
          <form onSubmit={onSearch} className="grid gap-3 md:grid-cols-[1fr_140px_140px_auto] md:items-end">
            <div className="grid gap-1.5">
              <Label htmlFor="keyword">검색어</Label>
              <Input
                id="keyword"
                placeholder="아이디 또는 이름"
                value={form.keyword ?? ''}
                onChange={(e) => setForm((f) => ({ ...f, keyword: e.target.value }))}
              />
            </div>
            <div className="grid gap-1.5">
              <Label>역할</Label>
              <Select
                value={form.role ?? ALL}
                onValueChange={(v) => setForm((f) => ({ ...f, role: v === ALL ? undefined : (v as UserRole) }))}
              >
                <SelectTrigger aria-label="역할">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectItem value={ALL}>전체</SelectItem>
                  {USER_ROLES.map((r) => (
                    <SelectItem key={r} value={r}>
                      {ROLE_LABEL[r]}
                    </SelectItem>
                  ))}
                </SelectContent>
              </Select>
            </div>
            <div className="grid gap-1.5">
              <Label>상태</Label>
              <Select
                value={form.enabled == null ? ALL : String(form.enabled)}
                onValueChange={(v) => setForm((f) => ({ ...f, enabled: v === ALL ? undefined : v === 'true' }))}
              >
                <SelectTrigger aria-label="상태">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectItem value={ALL}>전체</SelectItem>
                  <SelectItem value="true">사용</SelectItem>
                  <SelectItem value="false">사용 중지</SelectItem>
                </SelectContent>
              </Select>
            </div>
            <div className="flex gap-2">
              <Button type="button" variant="outline" onClick={onReset}>
                <RotateCcw /> 초기화
              </Button>
              <Button type="submit">
                <Search /> 조회
              </Button>
            </div>
          </form>
        </CardContent>
      </Card>

      <DataTable
        columns={columns}
        data={data?.content ?? []}
        totalElements={data?.totalElements ?? 0}
        pageIndex={pageParams.page}
        pageSize={pageParams.size}
        loading={isFetching}
        getRowId={(r) => String(r.id)}
        onPageChange={(page) => setPageParams((p) => ({ ...p, page }))}
        onPageSizeChange={(size) => setPageParams((p) => ({ ...p, size, page: 0 }))}
        sorting={sorting}
        onSortingChange={(s) =>
          setPageParams((p) => ({
            ...p,
            page: 0,
            sort: s[0]?.id ?? 'createdAt',
            direction: s[0] ? (s[0].desc ? 'DESC' : 'ASC') : 'DESC',
          }))
        }
      />

      <UserCreateDialog open={createOpen} onOpenChange={setCreateOpen} />
      <AccessReasonDialog
        open={excelOpen}
        onOpenChange={setExcelOpen}
        title="사용자 목록 엑셀 다운로드"
        onConfirm={(reason) => downloadUserExcel(search, reason)}
      />
      <ResetPasswordDialog loginId={resetTarget} onOpenChange={(open) => !open && setResetTarget(null)} />
      <ConfirmDialog
        open={confirm != null}
        onOpenChange={(open) => !open && setConfirm(null)}
        title={confirm ? `${confirmText(confirm).title}: ${confirm.row.loginId}` : ''}
        description={confirm ? confirmText(confirm).description : undefined}
        destructive={confirm?.kind === 'disable'}
        onConfirm={onConfirm}
      />
    </div>
  )
}
