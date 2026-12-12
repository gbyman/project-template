/**
 * 테스트 전용 Node 기능 (앱 tsconfig 에는 node 타입이 없다).
 */
interface NodeProcess {
  env: Record<string, string | undefined>
  on(event: 'unhandledRejection', listener: (reason: unknown) => void): void
  off(event: 'unhandledRejection', listener: (reason: unknown) => void): void
}

const nodeProcess = (globalThis as unknown as { process: NodeProcess }).process

/** 브라우저 시간대가 다른 사용자를 흉내 낸다 (Node 는 TZ 를 바꾸면 Date 가 바로 따른다) */
export function withTimeZone(timeZone: string, fn: () => void): void {
  const previous = nodeProcess.env.TZ
  nodeProcess.env.TZ = timeZone
  try {
    fn()
  } finally {
    if (previous === undefined) delete nodeProcess.env.TZ
    else nodeProcess.env.TZ = previous
  }
}

/** 처리되지 않은 Promise rejection 을 모은다. 끝나면 stop() */
export function trackUnhandledRejections() {
  const reasons: unknown[] = []
  const listener = (reason: unknown) => reasons.push(reason)
  nodeProcess.on('unhandledRejection', listener)
  return { reasons, stop: () => nodeProcess.off('unhandledRejection', listener) }
}
