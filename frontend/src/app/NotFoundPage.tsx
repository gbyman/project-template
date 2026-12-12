import { Link, useNavigate } from 'react-router'
import { Button } from '@/shared/ui/button'

export default function NotFoundPage() {
  const navigate = useNavigate()

  return (
    <div className="flex min-h-[60vh] flex-col items-center justify-center gap-3 text-center">
      <p className="text-5xl font-bold text-muted-foreground">404</p>
      <p className="text-sm text-muted-foreground">요청하신 페이지를 찾을 수 없습니다.</p>
      <div className="flex gap-2">
        <Button variant="outline" onClick={() => navigate(-1)}>
          이전 페이지
        </Button>
        <Button asChild variant="outline">
          <Link to="/" replace>
            홈으로
          </Link>
        </Button>
      </div>
    </div>
  )
}
