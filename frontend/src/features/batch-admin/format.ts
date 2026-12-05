/** 실행 값 표시 (예: retentionDays=365, baseDate=2026-12-01) */
export function formatParams(parameters: Record<string, string>): string {
  const entries = Object.entries(parameters)
  return entries.length === 0 ? '-' : entries.map(([k, v]) => `${k}=${v}`).join(', ')
}

export function formatElapsed(ms: number | null): string {
  if (ms == null) return '-'
  return ms < 1000 ? `${ms}ms` : `${(ms / 1000).toFixed(1)}s`
}
