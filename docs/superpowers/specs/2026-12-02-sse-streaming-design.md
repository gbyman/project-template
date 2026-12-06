# SSE 스트림 응답 설계 (AI 답변 텍스트 스트리밍)

- 작성일: 2026-12-02
- 상태: 설계 승인, 문서 검토 중 (구현 계획 작성 전)

## 1. 목적과 범위

AI(LLM) 답변처럼 생성되는 대로 텍스트를 조금씩 보내야 하는 API 를 위해, 백엔드 → 프론트 **스트림 응답 공통 인프라**를 만든다.
기존 `ApiResponse` + `ok(...)` 처럼 "공통 파일을 import 해서 쓰는" 방식으로 일관되게 사용한다.

| 구분 | 내용 |
|---|---|
| 포함 | 백엔드 스트림 응답 헬퍼, 프론트 스트림 클라이언트와 훅, 샘플 화면(가짜 AI 생성기), 테스트, 문서 |
| 제외 | 실제 AI 연동, 대화 이력 저장, 마크다운 표시, 끊긴 스트림 이어받기, 계속 열린 실시간 알림 연결 |

- 스트림 형태: **끝이 있는 스트림** (요청 1번 → 텍스트 조각 여러 개 → 종료)
- 고객사마다 AI 제공사가 다르므로(Azure OpenAI, 사내 LLM 등) 생성기는 인터페이스로 두고 현장에서 구현체만 교체한다.

## 2. 방식

**SSE(`text/event-stream`) + POST 요청 + 프론트는 `fetch` 로 읽기**

- 주요 AI 제공사의 스트리밍 API 가 SSE 라 실제 연동 시 변환이 적다. nginx 는 이미 버퍼링이 꺼져 있다. `curl -N` 으로 디버깅 가능.
- 브라우저 `EventSource` 는 쓰지 않는다: `Authorization` 헤더를 넣을 수 없고(이 템플릿은 access token 을 메모리 + Bearer 헤더로 전달) POST 본문도 보낼 수 없다.
- axios 는 브라우저에서 응답 본문을 스트림으로 읽을 수 없으므로 스트림 전용 클라이언트를 `fetch` 로 만든다.
- 검토 후 제외: NDJSON(이벤트 종류 규약을 직접 정해야 함), WebSocket(단발 질의응답에 과함, 인증/nginx/보안 설정이 별도로 필요).

## 3. 응답 형식 (프론트와의 계약)

```
event: delta
data: {"text":"안녕"}

event: delta
data: {"text":"하세요"}

event: done
data: {"traceId":"a1b2c3d4e5f6a7b8"}
```

중간 실패 시 (`code`/`message` 는 `ApiResponse.error` 와 같은 구조):

```
event: error
data: {"code":"C999","message":"일시적인 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.","traceId":"a1b2c3d4e5f6a7b8"}
```

규칙:

1. 스트림은 항상 `done` 또는 `error` **정확히 하나로 끝난다.**
2. 연결 유지용 주석 줄 `: ping` 을 주기적으로 보낼 수 있다 (클라이언트는 무시).
3. 스트림 시작 **전** 에러(401 인증, 400 입력값, 업무 에러)는 기존과 같은 일반 JSON `ApiResponse` + HTTP 상태코드로 응답한다.
4. 응답 헤더: `Content-Type: text/event-stream`, `Cache-Control: no-cache`, `X-Accel-Buffering: no`

## 4. 백엔드

### 4.1 공통 헬퍼 `common/api/SseStream.java`

```java
import static com.project.template.common.api.SseStream.stream;

@PostMapping(value = "/api/assistant/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
public SseEmitter chat(@Valid @RequestBody ChatRequest request) {
    return stream(out -> assistantService.answer(request.prompt(), out::delta));
}
```

- `stream(StreamTask task)` 은 `SseEmitter` 를 만들어 반환하고, `task` 를 스트림 전용 가상 스레드 executor 에서 실행한다. (공용 `applicationTaskExecutor` 는 `app.async.concurrency-limit` 로 제한될 수 있어, 수 분짜리 스트림이 permit 을 잡으면 `@Async` 작업과 다음 요청이 막힌다)
- `task` 는 `StreamWriter out` 을 받는다. `out.delta(String text)` 로 조각을 보낸다.
- 작업 스레드로 **MDC(traceId, userId)와 SecurityContext 를 전달**한다.
- 종료 처리:
  - 정상 종료: `done` 이벤트(traceId 포함) 전송 후 complete
  - `BusinessException`: 해당 `ErrorCode` 로 `error` 이벤트, WARN 로그
  - 그 외 예외: ERROR 로그(스택 포함) + `C999` `error` 이벤트. 내부 예외 메시지는 응답에 넣지 않는다.
- 스트림 종료 후(연결 끊김 또는 타임아웃) `out.delta()` 는 `StreamCancelledException` 을 던져 생성 루프를 중단한다 (AI 호출 비용 절감). 이 예외는 추가 이벤트를 보내지 않고 INFO 로그만 남긴다.
  - 연결 끊김(클라이언트 중지/창 닫기): 보낼 대상이 없으므로 이벤트 없이 종료
  - 타임아웃: `app.stream.timeout`(기본 5m) 초과 시 먼저 `error` 이벤트(코드 `C408`, "응답 시간이 초과되었습니다.")를 보내고 종료한다. 이후 생성기의 다음 `out.delta()` 가 위 예외로 중단된다.
    - C408 은 heartbeat 감시 루프가 기한(deadline)을 보고 보낸다. 컨테이너(SseEmitter) 타임아웃은 그보다 늦게(+heartbeat+30s) 두는 안전장치다: Spring 7.1 은 `onTimeout` 콜백 전에 emitter 를 완료 처리해 그 안에서 이벤트를 보낼 수 없다.
    - 컨테이너가 알리는 연결 끊김(`AsyncRequestNotUsableException`)과 commit 이후 비동기 타임아웃(`AsyncRequestTimeoutException`)은 `GlobalExceptionHandler` 에서 ERROR 없이 처리한다 (사용자 중지는 정상 동작).
- heartbeat: `app.stream.heartbeat`(기본 15s) 마다 `: ping` 주석 전송 (LB/프록시 유휴 연결 끊김 방지). 같은 executor 에서 스트림마다 가상 스레드 하나가 "종료될 때까지 heartbeat 간격만큼 대기 → ping" 을 반복하고, 스트림이 끝나면 즉시 빠져나온다. (`TaskScheduler` 는 테스트 profile 에서 스케줄링이 꺼져 있어 쓰지 않는다)
- 이벤트 전송(delta, ping, done, error)은 한 곳의 lock 으로 직렬화해, 작업 스레드와 heartbeat 스레드가 동시에 써도 이벤트가 섞이지 않고 종료 이벤트가 두 번 나가지 않게 한다.
- 응답 헤더 `X-Accel-Buffering: no` 를 설정한다.
- 설정은 `AppProperties.Stream(timeout, heartbeat)` 에 추가하고 `application.yml` 에서 환경변수로 받는다.

### 4.2 샘플 도메인 `sample/assistant/`

- `AssistantTextGenerator` (interface): `void generate(String prompt, Consumer<String> onToken)`
- `FakeAssistantTextGenerator` (기본 구현, `@Component`): 프롬프트를 인용한 정해진 답변을 단어 단위로 지연(`app.assistant.fake-delay`, 기본 50ms)시키며 내보낸다.
- `AssistantService.answer(prompt, onToken)`: 생성기 호출 + 로그
- `AssistantController`: `POST /api/assistant/chat` (`ChatRequest(@NotBlank @Size(max=4000) String prompt)`)
- 권한: 로그인 사용자 (기본 규칙 `anyRequest().authenticated()`)

### 4.3 기존 코드 변경

- `ControllerResponseConventionTest`: `SseEmitter` 반환을 허용 목록에 추가
- `CommonErrorCode`: `STREAM_TIMEOUT(408, "C408", "응답 시간이 초과되었습니다.")` 추가
- `RequestLoggingFilter`: `Accept: text/event-stream` 요청은 body 캡처(ContentCachingResponseWrapper)에서 제외. 캡처하면 응답 전체가 끝날 때까지 버퍼링되어 스트림이 한 번에 나간다 (`REQUEST_LOG_INCLUDE_BODY=true` + DEBUG 일 때)
- `SecurityConfig`: async dispatch 시 권한 재검사로 스트림 끝에 403 이 섞이는지 통합 테스트로 확인하고, 발생하면 `DispatcherType.ASYNC` 를 허용한다 (최초 요청에서 이미 인증/인가됨).

## 5. 프론트엔드

### 5.1 스트림 클라이언트 `shared/api/stream.ts`

```ts
await streamSse('/api/assistant/chat', { prompt }, {
  onDelta: (text) => { ... },
  signal,                    // AbortController (중지)
})
```

- 요청 헤더: `Authorization: Bearer {token}`, `X-Trace-Id`, `Content-Type: application/json`, `Accept: text/event-stream, application/json`
  - `application/json` 을 함께 보내야 스트림 시작 전 에러(400/401)를 서버가 JSON `ApiResponse` 로 쓸 수 있다 (Accept 가 `text/event-stream` 뿐이면 JSON 에러 본문을 쓰지 못할 수 있음)
- URL: `new URL(env.apiBaseUrl + path, window.location.href)` (fetch 는 axios baseURL 을 쓰지 않으므로 직접 조합)
- 스트림 시작 전 401: `refreshAccessToken()`(기존 단일 재발급 로직 재사용) 후 1회 재시도. 재발급 실패 시 기존처럼 세션 정리.
- 스트림 시작 전 그 외 실패: 응답 JSON 을 `ApiError` 로 변환 (`toApiError` 와 같은 규칙)
- `error` 이벤트 → `ApiError(code, message, traceId)` 로 reject
- `done`/`error` 없이 본문이 끝남 → `ApiError(STREAM_INTERRUPTED, "응답이 중간에 끊겼습니다.")`
- 연결 자체 실패(응답 전) → `ApiError(NETWORK)`. 응답을 받던 중 연결이 끊기거나 데이터가 깨지면 → `STREAM_INTERRUPTED`
- 응답이 JSON 이 아닌 실패(프록시 502 HTML 등) → `ApiError(HTTP_{status})`
- `signal` 로 중지 → `AbortError` 를 그대로 던진다 (훅에서 '중지됨' 상태로 처리)
- 파싱: `TextDecoder(stream: true)` 로 바이트 중간 한글 잘림 처리, 줄 단위 버퍼로 이벤트 경계(빈 줄)가 조각 사이에 걸쳐도 처리, `:` 주석 줄 무시, `data:` 여러 줄은 `\n` 으로 연결

### 5.2 훅 `shared/hooks/useSseStream.ts`

```ts
const { text, status, error, start, stop } = useSseStream()
// status: 'idle' | 'streaming' | 'done' | 'error' | 'stopped'
```

- `start(url, body)`: 이전 스트림이 있으면 중지 후 새로 시작, `text` 초기화 후 조각을 이어 붙인다.
- `stop()`: 중지 → `status = 'stopped'`
- 언마운트 시 자동 중지
- 스트림은 캐시 대상 서버 상태가 아니라 사용자 동작이므로 TanStack Query 대신 이 훅을 쓴다 (규칙 문서에 예외로 명시).

### 5.3 샘플 화면 `features/assistant/AssistantPage.tsx`

- 질문 입력(`Textarea`, 필수, 최대 4000자 - BE 와 동일) + 전송 버튼
- 답변 영역: 도착하는 대로 표시(`whitespace-pre-wrap`), 생성 중 깜박이는 커서
- 생성 중에는 전송 버튼 대신 **중지** 버튼
- 에러: 받은 답변은 유지, 그 아래에 `error.displayMessage`(메시지 + 문의코드) 표시. 토스트는 쓰지 않는다.
- 라우트 `/assistant`, 메뉴 "AI 어시스턴트 (샘플)"
- UI 는 `@/shared/ui` 컴포넌트와 토큰 색상만 사용

## 6. 인프라

- nginx: `proxy_buffering off` 이미 적용, gzip 대상에 `text/event-stream` 없음 → 변경 없음. 백엔드가 `X-Accel-Buffering: no` 를 보내 다른 프록시에서도 버퍼링 방지.
- heartbeat(15s) 로 nginx `proxy_read_timeout 300s` 와 LB 유휴 타임아웃 내에서 연결 유지
- IP 요청 제한: 스트림 1개 = 요청 1건으로 기존 제한과 충돌 없음

## 7. 테스트

### 백엔드
| 테스트 | 확인 |
|---|---|
| 정상 스트림 (통합) | `delta` 여러 개 → `done` 1개로 종료, `done.traceId` = 요청 traceId |
| 중간 업무 에러 (통합) | `BusinessException` → `error` 이벤트에 해당 code |
| 중간 예상 못 한 에러 (통합) | `C999`, 내부 예외 메시지 미노출 |
| 시작 전 에러 (통합) | 빈 prompt → 400 `ApiResponse` JSON, 토큰 없음 → 401 JSON |
| 스레드 전달 (통합) | 생성기 안에서 traceId(MDC)와 로그인 사용자 확인 가능 |
| async dispatch 보안 (통합) | 스트림이 403 없이 `done` 으로 끝남 |
| 연결 끊김 (단위) | 전송 실패 시 `StreamCancelledException` 으로 생성 중단, 에러 이벤트 없음 |
| 규칙 테스트 | `SseEmitter` 허용, 그 외 위반은 계속 실패 |

테스트용 생성기는 `@TestConfiguration` 으로 등록해 동작(정상/업무 에러/예외/컨텍스트 기록)을 제어한다.

### 프론트엔드 (Vitest + MSW 스트림 응답)
- `stream.ts`: 이벤트 경계가 조각 사이에 걸침, 한글 바이트 분할, `: ping` 무시, `error` 이벤트, `done` 없이 종료, 시작 전 401 → 재발급 후 재시도, 시작 전 400 → `ApiError`, 중지(Abort)
- `AssistantPage`: 글자가 점진적으로 표시, 중지 버튼으로 멈춤, 에러 메시지 + 문의코드 표시, 빈 입력 검증

### 수동 확인 (CI 외 1회)
`docker compose --profile app up` 후 nginx(3000)를 거쳐 `curl -N` 으로 호출해 첫 조각 도착 시간이 전체 시간보다 충분히 짧은지(버퍼링 없음) 확인한다.

## 8. 문서

- `docs/CONVENTIONS.md`: 스트림 응답 작성법(백엔드 `stream(...)`, 프론트 `streamSse`/`useSseStream`), 이벤트 계약, AI 연동 시 교체 지점(`AssistantTextGenerator` 구현체)
- `CLAUDE.md`: 스트림 응답 규칙 한 줄 요약
