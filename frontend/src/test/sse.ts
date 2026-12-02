import { HttpResponse } from 'msw'

/**
 * SSE(스트림 응답) 테스트 헬퍼 - 백엔드 SseStream 과 같은 형식으로 MSW 응답을 만든다.
 *   server.use(http.post('/api/assistant/chat', () => sseResponse([sseEvent('delta', { text: '안녕' }), sseEvent('done', {})])))
 */
const encoder = new TextEncoder()
const SSE_HEADERS = { 'Content-Type': 'text/event-stream', 'X-Trace-Id': 'sse-trace' }

/** 이벤트 1개 (Spring 처럼 "event:" 뒤에 공백 없음) */
export function sseEvent(event: string, data: unknown): string {
  return `event:${event}\ndata:${JSON.stringify(data)}\n\n`
}

/** 조각들을 순서대로 따로 보내고 닫는 응답. 조각 경계는 테스트가 정한다 */
export function sseResponse(chunks: Array<string | Uint8Array>) {
  const stream = new ReadableStream<Uint8Array>({
    async start(controller) {
      for (const chunk of chunks) {
        controller.enqueue(typeof chunk === 'string' ? encoder.encode(chunk) : chunk)
        await new Promise((resolve) => setTimeout(resolve, 0))
      }
      controller.close()
    },
  })
  return new HttpResponse(stream, { headers: SSE_HEADERS })
}

/** 테스트가 직접 조각을 밀어 넣는 응답 (진행 중 화면/중지 검증용). 닫지 않으면 계속 열려 있다 */
export function controlledSse() {
  let controller!: ReadableStreamDefaultController<Uint8Array>
  const stream = new ReadableStream<Uint8Array>({
    start(c) {
      controller = c
    },
  })
  return {
    response: () => new HttpResponse(stream, { headers: SSE_HEADERS }),
    push: (chunk: string) => controller.enqueue(encoder.encode(chunk)),
    close: () => controller.close(),
  }
}
