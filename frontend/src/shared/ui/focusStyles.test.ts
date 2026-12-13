import { describe, expect, it } from 'vitest'

/**
 * Tailwind v4: `outline-none` 은 outline-style 을 실제로 none 으로 만든다 (v3 의 `outline-none` 은 `outline-hidden` 으로 이름이 바뀜).
 * v3 습관대로 `focus:outline-none` 만 쓰면 키보드 포커스 표시가 사라지고 고대비(forced colors) 모드에서도 안 보인다.
 * 포커스 시 기본 테두리를 숨길 때는 `focus:outline-hidden` 과 함께 `focus-visible:ring-*` 같은 포커스 표시를 둔다.
 */
const sources = import.meta.glob<string>(['/src/**/*.{ts,tsx}', '!/src/**/*.test.{ts,tsx}'], {
  query: '?raw',
  import: 'default',
  eager: true,
})

describe('focus styles', () => {
  it('scans the source files', () => {
    expect(Object.keys(sources).length).toBeGreaterThan(50)
  })

  it('does not hide the focus outline with the Tailwind v3 focus:outline-none idiom', () => {
    const violations = Object.entries(sources).flatMap(([file, text]) =>
      [...text.matchAll(/\bfocus(?:-visible)?:outline-none\b/g)].map((m) => `${file}: ${m[0]}`),
    )
    expect(violations).toEqual([])
  })
})
