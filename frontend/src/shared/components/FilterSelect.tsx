import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/shared/ui/select'
import { FormField } from './FormField'

/** "전체" 값 (Radix Select 는 빈 문자열 값을 쓸 수 없다) - 화면에는 undefined 로 돌려준다 */
const ALL = '__ALL__'

/**
 * 검색폼의 선택 조건 - 맨 앞에 "전체"(조건 없음 = undefined)가 붙는다.
 * <pre>
 * &lt;FilterSelect label="역할" value={form.role} options={USER_ROLES} optionLabel={(r) => ROLE_LABEL[r]}
 *   onChange={(role) => setForm((f) => ({ ...f, role }))} /&gt;
 * </pre>
 */
export function FilterSelect<T extends string>({
  label,
  value,
  options,
  optionLabel = String,
  onChange,
  className,
}: {
  label: string
  value: T | undefined
  options: readonly T[]
  optionLabel?: (value: T) => string
  onChange: (value: T | undefined) => void
  className?: string
}) {
  return (
    <FormField label={label} className={className}>
      <Select value={value ?? ALL} onValueChange={(v) => onChange(v === ALL ? undefined : (v as T))}>
        <SelectTrigger aria-label={label}>
          <SelectValue />
        </SelectTrigger>
        <SelectContent>
          <SelectItem value={ALL}>전체</SelectItem>
          {options.map((o) => (
            <SelectItem key={o} value={o}>
              {optionLabel(o)}
            </SelectItem>
          ))}
        </SelectContent>
      </Select>
    </FormField>
  )
}
