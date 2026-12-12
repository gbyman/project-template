import { Component, type ErrorInfo, type ReactNode } from 'react'
import { Button } from '@/shared/ui/button'

interface Props {
  children: ReactNode
  fallback?: ReactNode
  /** 값이 바뀌면 에러 상태를 초기화한다 (예: location.key — 뒤로가기·메뉴 이동 시 에러 화면 탈출) */
  resetKey?: string | number
}

interface State {
  error: Error | null
}

/** 렌더링 중 예외로 흰 화면이 되는 것을 방지 */
export class ErrorBoundary extends Component<Props, State> {
  state: State = { error: null }

  static getDerivedStateFromError(error: Error): State {
    return { error }
  }

  componentDidUpdate(prevProps: Props) {
    if (this.state.error && prevProps.resetKey !== this.props.resetKey) {
      this.setState({ error: null })
    }
  }

  componentDidCatch(error: Error, info: ErrorInfo) {
    // 운영: Sentry / Application Insights 등으로 전송하는 지점
    console.error('[ErrorBoundary]', error, info.componentStack)
  }

  render() {
    if (this.state.error) {
      return (
        this.props.fallback ?? (
          <div className="flex min-h-[50vh] flex-col items-center justify-center gap-4 text-center">
            <h2 className="text-lg font-semibold">화면을 표시하는 중 문제가 발생했습니다.</h2>
            <p className="text-sm text-muted-foreground">잠시 후 다시 시도해 주세요.</p>
            <Button variant="outline" onClick={() => window.location.reload()}>
              새로고침
            </Button>
          </div>
        )
      )
    }
    return this.props.children
  }
}
