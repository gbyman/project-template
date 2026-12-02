import * as React from 'react'
import { cn } from '@/shared/lib/utils'

export function Skeleton({ className, ...props }: React.ComponentProps<'div'>) {
  return <div data-slot="skeleton" className={cn('animate-pulse rounded-md bg-muted', className)} {...props} />
}

export function Spinner({ className }: { className?: string }) {
  return (
    <span
      role="status"
      aria-label="loading"
      className={cn('inline-block size-5 animate-spin rounded-full border-2 border-primary border-r-transparent', className)}
    />
  )
}
