import { describe, expect, it } from 'vitest'
import { sampleMenus, sampleRoutes } from '@/features/sample'

describe('sample routes and menus', () => {
  it('keeps the sample URLs', () => {
    expect(sampleRoutes.map((r) => r.path)).toEqual(['sample/dashboard', 'notices', 'assistant', 'examples/virtual-table'])
  })

  it('has one menu per sample route', () => {
    expect(sampleMenus.map((m) => m.to)).toEqual(sampleRoutes.map((r) => `/${r.path}`))
  })
})
