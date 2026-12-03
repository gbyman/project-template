import { Suspense, type ReactNode } from 'react'
import { Spinner } from '@/shared/ui/skeleton'

/** lazy 페이지를 Suspense 로 감싼다 (페이지 단위 code splitting) */
export const page = (node: ReactNode) => (
  <Suspense
    fallback={
      <div className="flex h-40 items-center justify-center">
        <Spinner />
      </div>
    }
  >
    {node}
  </Suspense>
)
