import type { LucideIcon } from 'lucide-react'

/** 사이드바·모바일 드로어 메뉴 항목 */
export interface MenuItem {
  to: string
  label: string
  icon: LucideIcon
  /** true 면 하위 경로에서는 활성 표시하지 않음 (홈 '/') */
  end?: boolean
  /** 이 역할에게만 표시 (없으면 모두). 예: ['ADMIN'] */
  roles?: string[]
}
