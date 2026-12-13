import { Eye, FileText, Pin } from 'lucide-react'
import { Card, CardContent, CardHeader, CardTitle } from '@/shared/ui/card'
import { Skeleton } from '@/shared/ui/skeleton'
import { PageHeader } from '@/shared/components/PageHeader'
import { QueryError } from '@/shared/components/QueryError'
import { formatNumber } from '@/shared/lib/format'
import { useNoticeStats } from '@/features/sample/notice/api'
import { CATEGORY_LABEL } from '@/features/sample/notice/types'

export default function DashboardPage() {
  const { data, isLoading, error } = useNoticeStats()

  const total = data?.reduce((sum, s) => sum + s.total, 0) ?? 0
  const pinned = data?.reduce((sum, s) => sum + s.pinnedCount, 0) ?? 0
  const views = data?.reduce((sum, s) => sum + s.totalViews, 0) ?? 0

  const kpis = [
    { label: '전체 공지', value: total, icon: FileText },
    { label: '상단 고정', value: pinned, icon: Pin },
    { label: '누적 조회수', value: views, icon: Eye },
  ]

  const header = <PageHeader title="샘플 대시보드" description="MyBatis 집계 쿼리(/api/notices/stats)" />
  if (error && !data) {
    return (
      <div>
        {header}
        <QueryError error={error} fallback="통계를 불러오지 못했습니다." />
      </div>
    )
  }

  return (
    <div>
      {header}

      <div className="mb-6 grid gap-4 sm:grid-cols-3">
        {kpis.map((k) => (
          <Card key={k.label}>
            <CardHeader className="flex-row items-center justify-between">
              <CardTitle className="text-sm font-medium text-muted-foreground">{k.label}</CardTitle>
              <k.icon className="size-4 text-muted-foreground" />
            </CardHeader>
            <CardContent>
              {isLoading ? <Skeleton className="h-8 w-24" /> : <div className="text-2xl font-semibold tabular-nums">{formatNumber(k.value)}</div>}
            </CardContent>
          </Card>
        ))}
      </div>

      <Card>
        <CardHeader>
          <CardTitle>분류별 현황</CardTitle>
        </CardHeader>
        <CardContent className="grid gap-3">
          {isLoading && <Skeleton className="h-24 w-full" />}
          {data?.map((s) => {
            const ratio = total === 0 ? 0 : Math.round((s.total / total) * 100)
            return (
              <div key={s.category} className="grid grid-cols-[80px_1fr_60px] items-center gap-3 text-sm">
                <span className="text-muted-foreground">{CATEGORY_LABEL[s.category] ?? s.category}</span>
                <div className="h-2 overflow-hidden rounded-full bg-muted">
                  <div className="h-full rounded-full bg-primary" style={{ width: `${ratio}%` }} />
                </div>
                <span className="text-right tabular-nums">{formatNumber(s.total)}</span>
              </div>
            )
          })}
        </CardContent>
      </Card>
    </div>
  )
}
