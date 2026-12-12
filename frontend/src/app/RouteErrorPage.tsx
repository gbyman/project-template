import { useEffect } from 'react'
import { useNavigate, useRouteError } from 'react-router'
import { Button } from '@/shared/ui/button'

/** 라우트 로드(lazy chunk 실패 등)나 라우트 레벨 예외용 공통 에러 화면 */
export function RouteErrorPage() {
  const error = useRouteError()
  const navigate = useNavigate()

  useEffect(() => {
    console.error('[RouteError]', error)
  }, [error])

  return (
    <div className="flex min-h-[60vh] flex-col items-center justify-center gap-4 p-6 text-center">
      <h2 className="text-lg font-semibold">화면을 불러오는 중 문제가 발생했습니다.</h2>
      <p className="text-sm text-muted-foreground">잠시 후 다시 시도하거나 새로고침해 주세요.</p>
      <div className="flex gap-2">
        <Button variant="outline" onClick={() => navigate(-1)}>
          이전 페이지
        </Button>
        <Button variant="outline" onClick={() => window.location.reload()}>
          새로고침
        </Button>
      </div>
    </div>
  )
}
