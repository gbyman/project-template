import type { ReactNode } from 'react'
import { Label } from '@/shared/ui/label'

/** 라벨 + 입력 + 에러 메시지 묶음 (react-hook-form 과 함께 사용) */
export function FormField({
  label,
  htmlFor,
  error,
  required,
  children,
}: {
  label: string
  htmlFor?: string
  error?: string
  required?: boolean
  children: ReactNode
}) {
  return (
    <div className="grid content-start gap-1.5">
      <Label htmlFor={htmlFor}>
        {label}
        {required && <span className="text-destructive">*</span>}
      </Label>
      {children}
      {error && <p className="text-xs text-destructive">{error}</p>}
    </div>
  )
}
