import { PageHeader } from '@/shared/components/PageHeader'
import { Card, CardContent } from '@/shared/ui/card'
import { env } from '@/shared/config/env'
import { useAuthStore } from '@/features/auth/authStore'

/** 로그인 후 첫 화면. 업무 대시보드가 생기면 이 화면을 바꾸거나 index 라우트를 옮긴다 */
export default function HomePage() {
  const user = useAuthStore((s) => s.user)

  return (
    <div>
      <PageHeader title={`${user?.name ?? ''}님, 환영합니다`} description={env.appTitle} />
      <Card>
        <CardContent className="py-6 text-sm text-muted-foreground">왼쪽 메뉴에서 업무를 선택하세요.</CardContent>
      </Card>
    </div>
  )
}
