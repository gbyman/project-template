import { describe, expect, it } from 'vitest'

/**
 * 컨벤션 강제 (CLAUDE.md): 색상은 token class(bg-primary, text-muted-foreground 등)만 쓴다.
 * 팔레트 색(bg-black, text-red-500)·hex 는 index.css 토큰을 바꿔도 따라오지 않아 테마가 깨진다.
 */
const sources = import.meta.glob<string>(['/src/**/*.{ts,tsx}', '!/src/**/*.test.{ts,tsx}'], {
  query: '?raw',
  import: 'default',
  eager: true,
})

const PALETTE = 'black|white|(?:slate|gray|zinc|neutral|stone|red|orange|amber|yellow|lime|green|emerald|teal|cyan|sky|blue|indigo|violet|purple|fuchsia|pink|rose)-\\d{2,3}'
const UTILITY = 'bg|text|border|ring|fill|stroke|from|via|to|outline|divide|placeholder|accent|caret|decoration|shadow'
const HARD_CODED = new RegExp(`\\b(?:${UTILITY})-(?:${PALETTE})\\b|\\[#[0-9a-fA-F]{3,8}\\]`, 'g')

describe('color tokens', () => {
  it('scans the source files', () => {
    expect(Object.keys(sources).length).toBeGreaterThan(50)
  })

  it('uses token classes instead of palette colors or hex', () => {
    const violations = Object.entries(sources).flatMap(([file, text]) =>
      [...text.matchAll(HARD_CODED)].map((m) => `${file}: ${m[0]}`),
    )
    expect(violations).toEqual([])
  })
})
