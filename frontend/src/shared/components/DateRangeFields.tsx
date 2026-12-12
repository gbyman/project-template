import { useId } from 'react'
import { Button } from '@/shared/ui/button'
import { Input } from '@/shared/ui/input'
import { FormField } from '@/shared/components/FormField'
import { DEFAULT_DATE_PRESETS, dateRangeError, type DateRangePreset } from '@/shared/lib/date'
import { cn } from '@/shared/lib/utils'

interface Props {
  from?: string
  to?: string
  onChange: (next: { from: string; to: string }) => void
  label?: string
  fromLabel?: string
  toLabel?: string
  fromId?: string
  toId?: string
  showPresets?: boolean
  presets?: readonly DateRangePreset[]
  className?: string
}

/**
 * 기간 검색 필드 (시작일 ~ 종료일 + 빠른 기간 프리셋 + 시작>종료 사전 검증).
 * 화면은 포함 구간 [from, to] 로 입력받고, API 전송 시 rangeParams() 가 [from, toExclusive) 로 변환한다.
 */
export function DateRangeFields({
  from = '',
  to = '',
  onChange,
  label = '기간',
  fromLabel = '시작일',
  toLabel = '종료일',
  fromId,
  toId,
  showPresets = true,
  presets = DEFAULT_DATE_PRESETS,
  className,
}: Props) {
  const autoId = useId()
  const startId = fromId ?? `${autoId}-from`
  const endId = toId ?? `${autoId}-to`
  const error = dateRangeError(from, to)

  return (
    <FormField label={label} error={error} className={className}>
      <div className="flex flex-wrap items-center gap-1.5">
        <Input
          id={startId}
          type="date"
          aria-label={fromLabel}
          className="w-36"
          value={from}
          onChange={(e) => onChange({ from: e.target.value, to })}
        />
        <span className="text-muted-foreground" aria-hidden="true">
          ~
        </span>
        <Input
          id={endId}
          type="date"
          aria-label={toLabel}
          aria-invalid={!!error}
          className="w-36"
          value={to}
          onChange={(e) => onChange({ from, to: e.target.value })}
        />
        {showPresets && (
          <div className="flex items-center gap-1">
            {presets.map((preset) => (
              <Button
                key={preset.label}
                type="button"
                variant="outline"
                size="sm"
                className={cn('h-9 px-2 text-xs')}
                onClick={() => onChange(preset.range())}
              >
                {preset.label}
              </Button>
            ))}
          </div>
        )}
      </div>
    </FormField>
  )
}
