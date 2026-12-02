import { Link } from 'react-router'
import { Button } from '@/shared/ui/button'

export default function NotFoundPage() {
  return (
    <div className="flex min-h-[60vh] flex-col items-center justify-center gap-3 text-center">
      <p className="text-5xl font-bold text-muted-foreground">404</p>
      <p className="text-sm text-muted-foreground">요청하신 페이지를 찾을 수 없습니다.</p>
      <Button asChild variant="outline">
        <Link to="/">홈으로</Link>
      </Button>
    </div>
  )
}
