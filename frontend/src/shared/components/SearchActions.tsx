import { RotateCcw, Search } from 'lucide-react'
import { Button } from '@/shared/ui/button'

/** 검색폼 오른쪽 초기화 · 조회 버튼 (조회는 form submit) */
export function SearchActions({ onReset }: { onReset: () => void }) {
  return (
    <div className="flex gap-2">
      <Button type="button" variant="outline" onClick={onReset}>
        <RotateCcw /> 초기화
      </Button>
      <Button type="submit">
        <Search /> 조회
      </Button>
    </div>
  )
}
