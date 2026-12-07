/*
 * [샘플] Notice 타입.
 * 실제 프로젝트에서는 `npm run gen:api` 로 생성한 schema.d.ts 의 타입을 re-export 하는 것을 권장:
 *   import type { components } from '@/shared/api/schema'
 *   export type NoticeRow = components['schemas']['NoticeRow']
 */
export const NOTICE_CATEGORIES = ['GENERAL', 'SYSTEM', 'EVENT'] as const
export type NoticeCategory = (typeof NOTICE_CATEGORIES)[number]

export const CATEGORY_LABEL: Record<NoticeCategory, string> = {
  GENERAL: '일반',
  SYSTEM: '시스템',
  EVENT: '이벤트',
}

export interface NoticeRow {
  id: number
  title: string
  category: NoticeCategory
  pinned: boolean
  viewCount: number
  createdBy: string
  createdAt: string
}

export interface NoticeDetail extends NoticeRow {
  content: string
  updatedBy: string
  updatedAt: string
}

/** 검색 조건 - to 는 화면에서 고른 끝 날짜(포함). API 로는 다음 날을 toExclusive 로 보낸다 */
export interface NoticeSearch {
  keyword?: string
  category?: NoticeCategory
  from?: string
  to?: string
}

export interface NoticeForm {
  title: string
  content: string
  category: NoticeCategory
  pinned: boolean
}

export interface NoticeCategoryStat {
  category: NoticeCategory
  total: number
  pinnedCount: number
  totalViews: number
}
