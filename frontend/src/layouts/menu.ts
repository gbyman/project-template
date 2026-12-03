import type { LucideIcon } from 'lucide-react'

/** 사이드바 메뉴 항목 - 권한별 메뉴가 필요하면 roles 필드를 추가해 필터링 */
export interface MenuItem {
  to: string
  label: string
  icon: LucideIcon
  /** true 면 하위 경로에서는 활성 표시하지 않음 (홈 '/') */
  end?: boolean
}
