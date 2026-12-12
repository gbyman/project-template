/**
 * location.state.from 을 안전한 내부 경로로 정규화한다.
 * 외부 URL(http://, //)이나 /login 자체로의 리다이렉트 루프를 방지한다.
 */
export function safeRedirectPath(from: unknown, fallback = '/'): string {
  if (typeof from !== 'string') return fallback
  if (!from.startsWith('/') || from.startsWith('//')) return fallback
  if (from === '/login' || from.startsWith('/login?') || from.startsWith('/login#')) return fallback
  return from
}
