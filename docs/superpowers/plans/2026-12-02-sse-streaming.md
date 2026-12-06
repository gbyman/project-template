# SSE 스트림 응답 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 백엔드가 AI 답변 같은 텍스트를 생성되는 대로 SSE 로 보내고(`import static ...SseStream.stream`), 프론트가 그것을 받아 실시간으로 보여주는 공통 인프라 + 가짜 생성기 샘플 화면을 만든다.

**Architecture:** 백엔드는 `SseStream.stream(task)` 가 `SseEmitter` 를 만들고 작업을 가상 스레드 executor 에서 실행한다. 전송 상태(열림/닫힘, 단 한 번의 종료 이벤트, 전송 직렬화)는 `SseStreamSession` 이 맡고 단위 테스트로 검증한다. 프론트는 `fetch` 기반 `streamSse()` 가 SSE 를 파싱하고, `useSseStream()` 훅이 화면 상태(text/status/error)를 관리한다.

**Tech Stack:** Spring Boot 4.2 (Spring MVC `SseEmitter`, Spring Security 7), Java 25, JUnit 5 + MockMvc + Testcontainers / React 19, TypeScript, Vitest 5 + MSW 3 + Testing Library, react-hook-form + zod

**Spec:** `docs/superpowers/specs/2026-12-02-sse-streaming-design.md`

## Global Constraints

- 새 라이브러리 추가 없음 (백엔드 Gradle, 프론트 npm 모두)
- 운영 코드에서 `new Thread()` / `Executors` 직접 생성 금지 → `applicationTaskExecutor`(가상 스레드, MDC 전파) 사용
- 이벤트 이름: `delta` `{"text"}`, `done` `{"traceId"}`, `error` `{"code","message","traceId"}`. 스트림은 `done` 또는 `error` 정확히 하나로 끝난다
- 응답 헤더: `Content-Type: text/event-stream`, `Cache-Control: no-cache`, `X-Accel-Buffering: no`
- 새 에러 코드: `STREAM_TIMEOUT(408, "C408", "응답 시간이 초과되었습니다.")` (한 번 정한 코드는 변경 금지)
- 프론트 중간 끊김 에러: code `STREAM_INTERRUPTED`, message `"응답이 중간에 끊겼습니다."`
- 설정: `app.stream.timeout`(기본 `5m`, env `STREAM_TIMEOUT`), `app.stream.heartbeat`(기본 `15s`, env `STREAM_HEARTBEAT`), `app.assistant.fake-delay`(기본 `50ms`, env `ASSISTANT_FAKE_DELAY`)
- 질문(prompt): 필수, 최대 4000자 (BE `@NotBlank @Size(max = 4000)` = FE zod)
- 질문 내용은 로그에 남기지 않는다 (길이만)
- 프론트 요청 `Accept: text/event-stream, application/json`
- UI 는 `@/shared/ui` 컴포넌트 + token 색상 class 만 (hex/임의 색 금지)
- 라우트 `/assistant`, 메뉴 라벨 `AI 어시스턴트 (샘플)`
- 커밋은 로컬만. push 는 사용자 요청 시. 커밋 메시지 끝에 `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`

## Review Focus

1. **질문이 공백뿐이거나 4000자 초과** → 스트림을 열지 않고 400 `ApiResponse`(fieldErrors=prompt). 테스트: Task 2 `blankPrompt_*`, `tooLongPrompt_*`
2. **생성 중 다시 전송하거나 화면을 떠남** → 이전 요청이 서버까지 중지되고 이전 조각이 새 답변에 섞이지 않음. 테스트: Task 5 `start() while streaming…`, `aborts the stream on unmount`
3. **토큰 재발급 후에도 401** → 재시도는 1번뿐, 무한 반복 없이 401 `ApiError`. 테스트: Task 4 `does not retry more than once…`
4. **nginx/프록시가 JSON 이 아닌 502 페이지를 줌** → `HTTP_502` `ApiError` (JSON 파싱 에러로 죽지 않음). 테스트: Task 4 `maps a non-JSON error response…`
5. **응답이 5분(timeout)을 넘김** → `C408` 에러 이벤트로 끝나고, 생성기는 다음 조각에서 멈춤. 테스트: Task 1 `timeout_sendsC408ThenCancelsFurtherDeltas`

---

## File Structure

**Backend** (`backend/src/main/java/com/project/template/`)

| 파일 | 역할 |
|---|---|
| `common/api/SseStream.java` (신규) | 공개 API: `stream(StreamTask)`, `StreamTask`, `StreamWriter`. SseEmitter 생성·스레드 실행·heartbeat·헤더 |
| `common/api/SseStreamSession.java` (신규, package-private) | 전송 상태 머신: delta/ping/finish/fail/timeout, lock 직렬화, 종료 이벤트 1회 보장 |
| `common/api/StreamCancelledException.java` (신규) | 이미 닫힌 스트림에 쓰려 할 때 → 생성 중단 신호 |
| `common/api/SseStreamInitializer.java` (신규, package-private) | 시작 시 executor + 설정을 `SseStream` 에 주입 |
| `common/exception/CommonErrorCode.java` (수정) | `STREAM_TIMEOUT` 추가 |
| `config/properties/AppProperties.java` (수정) | `Stream`, `Assistant` 설정 |
| `common/logging/RequestLoggingFilter.java` (수정) | SSE 요청은 body 캡처 제외 |
| `sample/assistant/generator/AssistantTextGenerator.java` (신규) | AI 교체 지점 인터페이스 |
| `sample/assistant/generator/FakeAssistantTextGenerator.java` (신규) | 기본 가짜 생성기 |
| `sample/assistant/dto/ChatRequest.java` (신규) | 요청 DTO |
| `sample/assistant/service/AssistantService.java` (신규) | 생성기 호출 + 로그 |
| `sample/assistant/web/AssistantController.java` (신규) | `POST /api/assistant/chat` |
| `security/SecurityConfig.java` (조건부 수정) | async dispatch 가 막힐 때만 |

**Backend 테스트** (`backend/src/test/java/com/project/template/`): `common/api/SseStreamSessionTest.java`, `sample/assistant/generator/FakeAssistantTextGeneratorTest.java`, `sample/assistant/AssistantStreamIntegrationTest.java`, `common/logging/RequestLoggingFilterTest.java`, 수정: `common/api/ControllerResponseConventionTest.java`, `common/crypto/AesGcmCipherTest.java`

**Frontend** (`frontend/src/`)

| 파일 | 역할 |
|---|---|
| `shared/api/stream.ts` (신규) | `streamSse()`: fetch + SSE 파싱 + 에러 정규화 + 401 재발급 |
| `shared/hooks/useSseStream.ts` (신규) | 화면 상태 훅 (start/stop/언마운트 중지) |
| `test/sse.ts` (신규) | MSW SSE 응답 헬퍼: `sseEvent`, `sseResponse`, `controlledSse` |
| `features/assistant/AssistantPage.tsx` (신규) | 샘플 화면 |
| `app/router.tsx`, `layouts/AppLayout.tsx` (수정) | 라우트·메뉴 |
| 테스트: `shared/api/stream.test.ts`, `shared/hooks/useSseStream.test.ts`, `features/assistant/AssistantPage.test.tsx` | |

**Docs**: `docs/CONVENTIONS.md`, `CLAUDE.md`

---

### Task 1: 스트림 세션 (전송 상태 머신)

**Files:**
- Create: `backend/src/main/java/com/project/template/common/api/StreamCancelledException.java`
- Create: `backend/src/main/java/com/project/template/common/api/SseStream.java` (이 Task 에서는 인터페이스만)
- Create: `backend/src/main/java/com/project/template/common/api/SseStreamSession.java`
- Modify: `backend/src/main/java/com/project/template/common/exception/CommonErrorCode.java` (404/405/409/413 구역)
- Test: `backend/src/test/java/com/project/template/common/api/SseStreamSessionTest.java`

**Interfaces:**
- Produces:
  - `public final class SseStream` with nested `public interface StreamWriter { void delta(String text); }`, `public interface StreamTask { void run(StreamWriter out) throws Exception; }`
  - `public class StreamCancelledException extends RuntimeException` — `(String message)`, `(String message, Throwable cause)`
  - `final class SseStreamSession implements SseStream.StreamWriter` — `SseStreamSession(Sink sink, String traceId)`, `void delta(String)`, `void ping()`, `void finish()`, `void fail(ErrorCode code, String message)`, `void timeout()`, `void markClosed()`, `boolean isClosed()`, `boolean awaitClosed(Duration) throws InterruptedException`
  - `interface SseStreamSession.Sink { void event(String name, Object data) throws IOException; void comment(String text) throws IOException; void complete(); }`
  - 이벤트 데이터 record: `SseStreamSession.Delta(String text)`, `Done(String traceId)`, `ErrorEvent(String code, String message, String traceId)`
  - `CommonErrorCode.STREAM_TIMEOUT`

- [ ] **Step 1: 테스트가 컴파일될 최소 타입 작성 (인터페이스·예외)**

`StreamCancelledException.java`:
```java
package com.project.template.common.api;

/**
 * 이미 끝난 스트림(클라이언트 연결 끊김 / 타임아웃)에 조각을 보내려 할 때 발생.
 * 생성 루프(AI 호출 등)를 즉시 멈추는 신호로 쓴다. 에러 응답을 만들지 않는다.
 */
public class StreamCancelledException extends RuntimeException {

    public StreamCancelledException(String message) {
        super(message);
    }

    public StreamCancelledException(String message, Throwable cause) {
        super(message, cause);
    }
}
```

`SseStream.java` (Task 2 에서 `stream()` 추가):
```java
package com.project.template.common.api;

/**
 * 스트림 응답(SSE) 작성 헬퍼. 사용법은 Task 2 에서 stream() 과 함께 문서화한다.
 */
public final class SseStream {

    /** 작업이 텍스트 조각을 보내는 통로. 스트림이 이미 닫혔으면 {@link StreamCancelledException} */
    @FunctionalInterface
    public interface StreamWriter {
        void delta(String text);
    }

    /** 별도 스레드에서 실행될 스트림 작업 */
    @FunctionalInterface
    public interface StreamTask {
        void run(StreamWriter out) throws Exception;
    }

    private SseStream() {
    }
}
```

`CommonErrorCode.java` — `CONFLICT` 줄 바로 아래에 추가:
```java
    STREAM_TIMEOUT(HttpStatus.REQUEST_TIMEOUT, "C408", "응답 시간이 초과되었습니다."),
```

- [ ] **Step 2: 실패하는 단위 테스트 작성**

`SseStreamSessionTest.java`:
```java
package com.project.template.common.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import com.project.template.common.exception.CommonErrorCode;
import org.junit.jupiter.api.Test;

class SseStreamSessionTest {

    /** 보낸 내용을 기록하는 가짜 전송 대상. failOnSend=true 면 클라이언트가 끊긴 것처럼 IOException */
    static class RecordingSink implements SseStreamSession.Sink {
        final List<String> sent = Collections.synchronizedList(new ArrayList<>());
        volatile boolean failOnSend;
        volatile boolean completed;

        @Override
        public void event(String name, Object data) throws IOException {
            if (failOnSend) {
                throw new IOException("Broken pipe");
            }
            sent.add(name + " " + data);
        }

        @Override
        public void comment(String text) throws IOException {
            if (failOnSend) {
                throw new IOException("Broken pipe");
            }
            sent.add(":" + text);
        }

        @Override
        public void complete() {
            completed = true;
        }
    }

    private final RecordingSink sink = new RecordingSink();
    private final SseStreamSession session = new SseStreamSession(sink, "trace-1");

    @Test
    void deltasThenFinish_sendsDoneWithTraceIdAndCompletes() {
        session.delta("안녕");
        session.delta("하세요");
        session.finish();

        assertThat(sink.sent).containsExactly(
                "delta Delta[text=안녕]",
                "delta Delta[text=하세요]",
                "done Done[traceId=trace-1]");
        assertThat(sink.completed).isTrue();
        assertThat(session.isClosed()).isTrue();
    }

    @Test
    void fail_sendsErrorEventWithCodeMessageAndTraceId() {
        session.fail(CommonErrorCode.INTERNAL_ERROR, CommonErrorCode.INTERNAL_ERROR.message());

        assertThat(sink.sent).containsExactly(
                "error ErrorEvent[code=C999, message=일시적인 오류가 발생했습니다. 잠시 후 다시 시도해 주세요., traceId=trace-1]");
        assertThat(sink.completed).isTrue();
    }

    @Test
    void onlyTheFirstTerminalEventIsSent() {
        session.finish();
        session.fail(CommonErrorCode.INTERNAL_ERROR, "무시되어야 함");
        session.timeout();

        assertThat(sink.sent).containsExactly("done Done[traceId=trace-1]");
    }

    @Test
    void deltaAfterClose_throwsCancelledWithoutSending() {
        session.markClosed();

        assertThatThrownBy(() -> session.delta("늦은 조각")).isInstanceOf(StreamCancelledException.class);
        assertThat(sink.sent).isEmpty();
    }

    @Test
    void sendFailure_cancelsTheTaskAndNeverSendsTerminalEvent() {
        sink.failOnSend = true;

        assertThatThrownBy(() -> session.delta("조각")).isInstanceOf(StreamCancelledException.class);
        assertThat(session.isClosed()).isTrue();

        sink.failOnSend = false;
        session.finish();
        assertThat(sink.sent).isEmpty();
        assertThat(sink.completed).isFalse();
    }

    @Test
    void timeout_sendsC408ThenCancelsFurtherDeltas() {
        session.delta("부분");
        session.timeout();

        assertThat(sink.sent).containsExactly(
                "delta Delta[text=부분]",
                "error ErrorEvent[code=C408, message=응답 시간이 초과되었습니다., traceId=trace-1]");
        assertThat(sink.completed).isTrue();
        assertThatThrownBy(() -> session.delta("다음")).isInstanceOf(StreamCancelledException.class);
    }

    @Test
    void ping_sendsCommentOnlyWhileOpen() {
        session.ping();
        session.finish();
        session.ping();

        assertThat(sink.sent).containsExactly(":ping", "done Done[traceId=trace-1]");
    }

    @Test
    void pingFailure_closesQuietly() {
        sink.failOnSend = true;

        session.ping();   // 예외를 던지지 않는다 (heartbeat 스레드)

        assertThat(session.isClosed()).isTrue();
    }

    @Test
    void awaitClosed_returnsTrueImmediatelyWhenClosed_falseOnTimeoutWhileOpen() throws Exception {
        assertThat(session.awaitClosed(Duration.ofMillis(10))).isFalse();

        session.markClosed();
        long start = System.nanoTime();
        assertThat(session.awaitClosed(Duration.ofSeconds(5))).isTrue();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
    }

    @Test
    void sendsFromTwoThreadsNeverOverlap() throws Exception {
        AtomicBoolean inFlight = new AtomicBoolean();
        AtomicBoolean overlapped = new AtomicBoolean();
        SseStreamSession.Sink slowSink = new SseStreamSession.Sink() {
            @Override
            public void event(String name, Object data) {
                write();
            }

            @Override
            public void comment(String text) {
                write();
            }

            @Override
            public void complete() {
            }

            private void write() {
                if (!inFlight.compareAndSet(false, true)) {
                    overlapped.set(true);
                }
                try {
                    Thread.sleep(1);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                inFlight.set(false);
            }
        };
        SseStreamSession shared = new SseStreamSession(slowSink, "t");

        Thread worker = Thread.ofVirtual().start(() -> {
            for (int i = 0; i < 50; i++) {
                shared.delta("x");
            }
        });
        Thread heartbeat = Thread.ofVirtual().start(() -> {
            for (int i = 0; i < 50; i++) {
                shared.ping();
            }
        });
        worker.join();
        heartbeat.join();

        assertThat(overlapped).as("작업 스레드와 heartbeat 의 전송이 겹치면 이벤트가 섞인다").isFalse();
    }
}
```

- [ ] **Step 3: 실패 확인**

Run: `cd backend && ./gradlew test --tests 'com.project.template.common.api.SseStreamSessionTest'`
Expected: FAIL — 컴파일 에러 `cannot find symbol: class SseStreamSession`

- [ ] **Step 4: `SseStreamSession` 구현**

```java
package com.project.template.common.api;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.exception.ErrorCode;

/**
 * 스트림 1개의 전송 상태.
 * <ul>
 *   <li>모든 전송(delta / ping / done / error)은 lock 으로 직렬화 → 작업 스레드와 heartbeat 스레드의 이벤트가 섞이지 않음</li>
 *   <li>종료 이벤트(done 또는 error)는 처음 한 번만 전송</li>
 *   <li>닫힌 뒤의 delta 는 {@link StreamCancelledException} → 생성 루프 중단</li>
 * </ul>
 */
final class SseStreamSession implements SseStream.StreamWriter {

    /** 실제 전송 대상 (운영: SseEmitter, 테스트: 기록용 가짜) */
    interface Sink {
        void event(String name, Object data) throws IOException;

        void comment(String text) throws IOException;

        void complete();
    }

    public record Delta(String text) {
    }

    public record Done(String traceId) {
    }

    public record ErrorEvent(String code, String message, String traceId) {
    }

    private final Sink sink;
    private final String traceId;
    private final ReentrantLock lock = new ReentrantLock();
    private final CountDownLatch closed = new CountDownLatch(1);

    SseStreamSession(Sink sink, String traceId) {
        this.sink = sink;
        this.traceId = traceId;
    }

    @Override
    public void delta(String text) {
        lock.lock();
        try {
            if (isClosed()) {
                throw new StreamCancelledException("stream already closed");
            }
            sink.event("delta", new Delta(text));
        } catch (IOException | IllegalStateException e) {
            markClosed();
            throw new StreamCancelledException("client disconnected", e);
        } finally {
            lock.unlock();
        }
    }

    /** 연결 유지용 주석. 실패하면 조용히 닫는다 (작업 스레드는 다음 delta 에서 멈춘다) */
    void ping() {
        lock.lock();
        try {
            if (!isClosed()) {
                sink.comment("ping");
            }
        } catch (IOException | IllegalStateException e) {
            markClosed();
        } finally {
            lock.unlock();
        }
    }

    void finish() {
        terminate("done", new Done(traceId));
    }

    void fail(ErrorCode code, String message) {
        terminate("error", new ErrorEvent(code.code(), message, traceId));
    }

    void timeout() {
        fail(CommonErrorCode.STREAM_TIMEOUT, CommonErrorCode.STREAM_TIMEOUT.message());
    }

    /** 더 보내지 않는다 (클라이언트 연결 끊김 / 컨테이너 완료 콜백) */
    void markClosed() {
        closed.countDown();
    }

    boolean isClosed() {
        return closed.getCount() == 0;
    }

    /** heartbeat 대기. 닫히면 즉시 true, 시간이 지나면 false */
    boolean awaitClosed(Duration timeout) throws InterruptedException {
        return closed.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    private void terminate(String event, Object data) {
        lock.lock();
        try {
            if (isClosed()) {
                return;
            }
            markClosed();
            try {
                sink.event(event, data);
            } catch (IOException | IllegalStateException e) {
                return;   // 받을 클라이언트가 없음. 컨테이너가 정리한다
            }
            sink.complete();
        } finally {
            lock.unlock();
        }
    }
}
```

- [ ] **Step 5: 통과 확인**

Run: `cd backend && ./gradlew test --tests 'com.project.template.common.api.SseStreamSessionTest'`
Expected: PASS (10 tests)

- [ ] **Step 6: 변이 확인 (테스트가 실제로 잡는지)**

`delta()` 의 `lock.lock();` 과 `lock.unlock();`, `ping()` 의 같은 두 줄을 임시로 주석 처리 → 같은 명령 실행 → `sendsFromTwoThreadsNeverOverlap` FAIL 확인 → 원복.
`terminate()` 의 `if (isClosed()) { return; }` 를 임시 삭제 → `onlyTheFirstTerminalEventIsSent` FAIL 확인 → 원복.

- [ ] **Step 7: Commit**

```bash
git add backend/src/main/java/com/project/template/common/api/StreamCancelledException.java \
        backend/src/main/java/com/project/template/common/api/SseStream.java \
        backend/src/main/java/com/project/template/common/api/SseStreamSession.java \
        backend/src/main/java/com/project/template/common/exception/CommonErrorCode.java \
        backend/src/test/java/com/project/template/common/api/SseStreamSessionTest.java
git commit -m "Add SSE stream session state machine

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 2: `stream()` 헬퍼 + 샘플 어시스턴트 API

**Files:**
- Modify: `backend/src/main/java/com/project/template/config/properties/AppProperties.java`
- Modify: `backend/src/main/resources/application.yml` (`app:` 아래)
- Modify: `backend/src/test/java/com/project/template/common/crypto/AesGcmCipherTest.java:14`
- Modify: `backend/src/main/java/com/project/template/common/api/SseStream.java`
- Create: `backend/src/main/java/com/project/template/common/api/SseStreamInitializer.java`
- Create: `backend/src/main/java/com/project/template/sample/assistant/generator/AssistantTextGenerator.java`
- Create: `backend/src/main/java/com/project/template/sample/assistant/generator/FakeAssistantTextGenerator.java`
- Create: `backend/src/main/java/com/project/template/sample/assistant/dto/ChatRequest.java`
- Create: `backend/src/main/java/com/project/template/sample/assistant/service/AssistantService.java`
- Create: `backend/src/main/java/com/project/template/sample/assistant/web/AssistantController.java`
- Modify: `backend/src/test/java/com/project/template/common/api/ControllerResponseConventionTest.java`
- Test: `backend/src/test/java/com/project/template/sample/assistant/generator/FakeAssistantTextGeneratorTest.java`
- Test: `backend/src/test/java/com/project/template/sample/assistant/AssistantStreamIntegrationTest.java`
- (조건부) Modify: `backend/src/main/java/com/project/template/security/SecurityConfig.java`

**Interfaces:**
- Consumes: Task 1 의 `SseStream.StreamTask/StreamWriter`, `SseStreamSession`(+`Sink`, `finish/fail/timeout/ping/markClosed/awaitClosed`), `StreamCancelledException`, `CommonErrorCode.STREAM_TIMEOUT`
- Produces:
  - `public static SseEmitter SseStream.stream(StreamTask task)`; `static void SseStream.configure(TaskExecutor executor, AppProperties.Stream config)`
  - `AppProperties.stream()` → `Stream(Duration timeout, Duration heartbeat)`, `AppProperties.assistant()` → `Assistant(Duration fakeDelay)` (AppProperties 생성자 인자 9개: jwt, cors, crypto, async, requestLog, file, login, stream, assistant)
  - `POST /api/assistant/chat` (body `{"prompt": string}`, produces `text/event-stream`)
  - `AssistantTextGenerator#generate(String prompt, Consumer<String> onToken)`

- [ ] **Step 1: 설정 추가**

`AppProperties.java` — record 헤더의 마지막 인자 뒤에 두 개 추가:
```java
        @DefaultValue Login login,
        @DefaultValue Stream stream,
        @DefaultValue Assistant assistant) {
```
`Login` record 아래에 추가:
```java
    /** 스트림 응답(SSE): timeout 초과 시 C408 에러 이벤트 후 종료, heartbeat 주기로 ": ping" 전송 */
    public record Stream(
            @DefaultValue("5m") Duration timeout,
            @DefaultValue("15s") Duration heartbeat) {
    }

    /** [샘플] AI 어시스턴트: 가짜 생성기가 단어 사이에 쉬는 시간 */
    public record Assistant(@DefaultValue("50ms") Duration fakeDelay) {
    }
```

`application.yml` — `app.login` 블록 바로 아래:
```yaml
  stream:
    timeout: ${STREAM_TIMEOUT:5m}
    heartbeat: ${STREAM_HEARTBEAT:15s}
  assistant:
    fake-delay: ${ASSISTANT_FAKE_DELAY:50ms}
```

`AesGcmCipherTest.java:14` — 인자 2개 추가:
```java
        return new AesGcmCipher(new AppProperties(null, null, new AppProperties.Crypto(key), null, null, null, null, null, null));
```

Run: `cd backend && ./gradlew compileTestJava`
Expected: BUILD SUCCESSFUL

- [ ] **Step 2: 가짜 생성기 실패 테스트 작성**

`FakeAssistantTextGeneratorTest.java`:
```java
package com.project.template.sample.assistant.generator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.project.template.common.api.StreamCancelledException;
import org.junit.jupiter.api.Test;

class FakeAssistantTextGeneratorTest {

    private final FakeAssistantTextGenerator generator = new FakeAssistantTextGenerator(Duration.ZERO);

    @Test
    void streamsAnswerWordByWord_joiningBackToTheFullAnswer() {
        List<String> tokens = new ArrayList<>();

        generator.generate("휴가 신청 방법", tokens::add);

        assertThat(tokens).hasSizeGreaterThan(5);
        assertThat(String.join("", tokens))
                .isEqualTo(FakeAssistantTextGenerator.answerFor("휴가 신청 방법"))
                .contains("\"휴가 신청 방법\"");
    }

    @Test
    void quotesAtMost30CharactersOfThePrompt() {
        String answer = FakeAssistantTextGenerator.answerFor("가".repeat(100));

        assertThat(answer).contains("가".repeat(30) + "…").doesNotContain("가".repeat(31));
    }

    @Test
    void stopsAsSoonAsTheStreamIsCancelled() {
        AtomicInteger received = new AtomicInteger();

        assertThatThrownBy(() -> generator.generate("질문", token -> {
            if (received.incrementAndGet() == 3) {
                throw new StreamCancelledException("client disconnected");
            }
        })).isInstanceOf(StreamCancelledException.class);
        assertThat(received).hasValue(3);
    }
}
```

Run: `cd backend && ./gradlew test --tests 'com.project.template.sample.assistant.generator.*'`
Expected: FAIL — 컴파일 에러 `cannot find symbol: class FakeAssistantTextGenerator`

- [ ] **Step 3: 생성기 인터페이스 + 가짜 구현**

`AssistantTextGenerator.java`:
```java
package com.project.template.sample.assistant.generator;

import java.util.function.Consumer;

/**
 * AI 답변 생성기 - 실제 AI 연동 시 교체 지점.
 * <p>
 * 고객사 AI(Azure OpenAI, 사내 LLM 등)를 붙일 때 이 인터페이스 구현체를 {@code @Primary} bean 으로 등록하거나
 * {@link FakeAssistantTextGenerator} 를 삭제한다. 제공사의 스트리밍 응답에서 텍스트 조각이 올 때마다 onToken 을 호출한다.
 * <p>
 * onToken 이 {@code StreamCancelledException} 을 던지면(사용자 중지/연결 끊김) 잡지 말고 그대로 던져
 * AI 호출을 즉시 끝낸다 (비용 절감).
 */
public interface AssistantTextGenerator {

    void generate(String prompt, Consumer<String> onToken);
}
```

`FakeAssistantTextGenerator.java`:
```java
package com.project.template.sample.assistant.generator;

import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

import com.project.template.common.api.StreamCancelledException;
import com.project.template.config.properties.AppProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * [샘플] 가짜 AI. 질문을 인용한 정해진 답변을 단어 단위로 천천히 보낸다 (app.assistant.fake-delay).
 */
@Component
public class FakeAssistantTextGenerator implements AssistantTextGenerator {

    private static final int QUOTE_MAX = 30;

    private final Duration delay;

    @Autowired
    public FakeAssistantTextGenerator(AppProperties properties) {
        this(properties.assistant().fakeDelay());
    }

    FakeAssistantTextGenerator(Duration delay) {
        this.delay = delay;
    }

    @Override
    public void generate(String prompt, Consumer<String> onToken) {
        for (String token : tokens(answerFor(prompt))) {
            pause();
            onToken.accept(token);
        }
    }

    static String answerFor(String prompt) {
        String quote = prompt.strip();
        if (quote.length() > QUOTE_MAX) {
            quote = quote.substring(0, QUOTE_MAX) + "…";
        }
        return "\"" + quote + "\" 에 대한 샘플 답변입니다.\n"
                + "이 문장은 가짜 생성기(FakeAssistantTextGenerator)가 단어 단위로 보내고 있습니다. "
                + "실제 AI 를 연결하려면 AssistantTextGenerator 구현체를 추가하세요.";
    }

    /** 공백을 앞 단어에 붙여 자른다 → 다시 이어 붙이면 원문과 같다 */
    private static List<String> tokens(String text) {
        return List.of(text.split("(?<=\\s)"));
    }

    private void pause() {
        if (delay.isZero()) {
            return;
        }
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StreamCancelledException("interrupted", e);
        }
    }
}
```

Run: `cd backend && ./gradlew test --tests 'com.project.template.sample.assistant.generator.*'`
Expected: PASS (3 tests)

- [ ] **Step 4: 통합 테스트 작성 (엔드포인트가 없어 실패해야 함)**

`AssistantStreamIntegrationTest.java`:
```java
package com.project.template.sample.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.logging.MdcKeys;
import com.project.template.sample.assistant.generator.AssistantTextGenerator;
import com.project.template.security.SecurityUtils;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 스트림 응답 통합 테스트 - 실제 필터 체인(traceId, Security, async dispatch) + SseStream + 컨트롤러.
 * 생성기는 테스트마다 동작을 바꿀 수 있는 ScriptedGenerator 로 교체한다.
 */
class AssistantStreamIntegrationTest extends ApiIntegrationTestBase {

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        ScriptedGenerator scriptedGenerator() {
            return new ScriptedGenerator();
        }
    }

    /** 테스트가 정한 대로 조각을 보내고, 작업 스레드에서 본 traceId / 로그인 사용자를 기록 */
    static class ScriptedGenerator implements AssistantTextGenerator {
        volatile BiConsumer<String, Consumer<String>> behavior = (prompt, out) -> { };
        volatile boolean called;
        volatile String seenTraceId;
        volatile String seenLoginId;

        @Override
        public void generate(String prompt, Consumer<String> onToken) {
            called = true;
            seenTraceId = MDC.get(MdcKeys.TRACE_ID);
            seenLoginId = SecurityUtils.currentLoginId().orElse(null);
            behavior.accept(prompt, onToken);
        }
    }

    record Event(String name, String data) {
    }

    @Autowired
    ScriptedGenerator generator;

    private User user;

    @BeforeEach
    void setUp() {
        user = createUser(UserRole.USER);
        generator.behavior = (prompt, out) -> { };
        generator.called = false;
        generator.seenTraceId = null;
        generator.seenLoginId = null;
    }

    private MockHttpServletRequestBuilder chat(String json, String traceId) {
        return post("/api/assistant/chat")
                .header(AUTHORIZATION, bearer(user))
                .header(MdcKeys.TRACE_ID_HEADER, traceId)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)   // 프론트 stream.ts 와 같은 Accept
                .content(json);
    }

    /** 스트림을 끝까지 받는다. async dispatch 도 실제 필터 체인(Security 포함)을 거친다 */
    private MvcResult stream(String json, String traceId) throws Exception {
        MvcResult started = mvc.perform(chat(json, traceId)).andExpect(request().asyncStarted()).andReturn();
        return mvc.perform(asyncDispatch(started)).andExpect(status().isOk()).andReturn();
    }

    private static List<Event> events(MvcResult result) throws Exception {
        List<Event> events = new ArrayList<>();
        for (String block : result.getResponse().getContentAsString(StandardCharsets.UTF_8).split("\n\n")) {
            String name = null;
            StringBuilder data = new StringBuilder();
            for (String line : block.split("\n")) {
                if (line.startsWith("event:")) {
                    name = line.substring("event:".length()).strip();
                } else if (line.startsWith("data:")) {
                    data.append(line.substring("data:".length()).strip());
                }
            }
            if (name != null) {
                events.add(new Event(name, data.toString()));
            }
        }
        return events;
    }

    @Test
    void streamsDeltasThenDone_withStreamingHeaders() throws Exception {
        generator.behavior = (prompt, out) -> {
            out.accept("안녕");
            out.accept("하세요");
        };

        MvcResult result = stream("{\"prompt\":\"인사\"}", "trace-stream-ok1");

        List<Event> events = events(result);
        assertThat(events).extracting(Event::name).containsExactly("delta", "delta", "done");
        assertThat(JsonPath.<String>read(events.get(0).data(), "$.text")).isEqualTo("안녕");
        assertThat(JsonPath.<String>read(events.get(1).data(), "$.text")).isEqualTo("하세요");
        assertThat(JsonPath.<String>read(events.get(2).data(), "$.traceId")).isEqualTo("trace-stream-ok1");
        assertThat(result.getResponse().getContentType()).startsWith(MediaType.TEXT_EVENT_STREAM_VALUE);
        assertThat(result.getResponse().getHeader("X-Accel-Buffering")).isEqualTo("no");
        assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-cache");
    }

    @Test
    void asyncDispatchIsNotBlockedBySecurity() throws Exception {
        // 최초 요청에서 인증/인가를 통과한 스트림이 async 재디스패치에서 403 으로 바뀌지 않아야 한다
        MvcResult result = stream("{\"prompt\":\"q\"}", "trace-async-sec1");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(events(result)).extracting(Event::name).containsExactly("done");
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain("\"A100\"");
    }

    @Test
    void generatorSeesTraceIdAndLoggedInUser() throws Exception {
        stream("{\"prompt\":\"q\"}", "trace-ctx-00001");

        assertThat(generator.seenTraceId).isEqualTo("trace-ctx-00001");
        assertThat(generator.seenLoginId).isEqualTo(user.getLoginId());
    }

    @Test
    void businessErrorMidStream_endsWithErrorEventOfThatCode() throws Exception {
        generator.behavior = (prompt, out) -> {
            out.accept("부분");
            throw new BusinessException(CommonErrorCode.CONFLICT);
        };

        List<Event> events = events(stream("{\"prompt\":\"q\"}", "trace-biz-err01"));

        assertThat(events).extracting(Event::name).containsExactly("delta", "error");
        String error = events.get(1).data();
        assertThat(JsonPath.<String>read(error, "$.code")).isEqualTo("C409");
        assertThat(JsonPath.<String>read(error, "$.message")).isEqualTo(CommonErrorCode.CONFLICT.message());
        assertThat(JsonPath.<String>read(error, "$.traceId")).isEqualTo("trace-biz-err01");
    }

    @Test
    void unexpectedErrorMidStream_isC999WithoutInternalMessage() throws Exception {
        generator.behavior = (prompt, out) -> {
            throw new IllegalStateException("db password=secret123");
        };

        MvcResult result = stream("{\"prompt\":\"q\"}", "trace-unexpected1");

        List<Event> events = events(result);
        assertThat(events).extracting(Event::name).containsExactly("error");
        assertThat(JsonPath.<String>read(events.get(0).data(), "$.code")).isEqualTo("C999");
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain("secret123");
    }

    @Test
    void blankPrompt_returns400ApiResponseWithoutStreaming() throws Exception {
        mvc.perform(chat("{\"prompt\":\"   \"}", "trace-blank-0001"))
                .andExpect(status().isBadRequest())
                .andExpect(request().asyncNotStarted())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("prompt"));
        assertThat(generator.called).isFalse();
    }

    @Test
    void tooLongPrompt_returns400ApiResponseWithoutStreaming() throws Exception {
        mvc.perform(chat("{\"prompt\":\"" + "a".repeat(4001) + "\"}", "trace-long-00001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("prompt"));
        assertThat(generator.called).isFalse();
    }

    @Test
    void withoutToken_returns401ApiResponse() throws Exception {
        mvc.perform(post("/api/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
                        .content("{\"prompt\":\"q\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("A001"));
        assertThat(generator.called).isFalse();
    }
}
```

Run: `cd backend && ./gradlew test --tests 'com.project.template.sample.assistant.AssistantStreamIntegrationTest'` (Docker 필요)
Expected: FAIL — 엔드포인트가 없어 `Async not started` / 404 등으로 다수 실패

- [ ] **Step 5: `SseStream.stream()` + 초기화 구현**

`SseStream.java` 전체 교체:
```java
package com.project.template.common.api;

import java.io.IOException;
import java.time.Duration;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.exception.ErrorCode;
import com.project.template.common.logging.MdcKeys;
import com.project.template.config.properties.AppProperties;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.concurrent.DelegatingSecurityContextRunnable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 스트림 응답(SSE) 작성 헬퍼 - AI 답변처럼 생성되는 대로 텍스트를 보낼 때.
 * <pre>
 * import static com.project.template.common.api.SseStream.stream;
 *
 * &#64;PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
 * public SseEmitter chat(&#64;Valid &#64;RequestBody ChatRequest request) {
 *     return stream(out -> assistantService.answer(request.prompt(), out::delta));
 * }
 * </pre>
 * 이벤트: {@code delta {text}} … → {@code done {traceId}} 또는 {@code error {code,message,traceId}} (정확히 하나).
 * <ul>
 *   <li>작업은 가상 스레드(applicationTaskExecutor)에서 실행. traceId/userId(MDC)와 로그인 사용자(SecurityContext) 전달</li>
 *   <li>BusinessException → 해당 코드의 error 이벤트, 그 외 예외 → C999 (내부 메시지 미노출)</li>
 *   <li>사용자 중지/연결 끊김 → out.delta() 가 StreamCancelledException 을 던져 작업 중단</li>
 *   <li>app.stream.timeout 초과 → C408 error 이벤트, app.stream.heartbeat 마다 ": ping"</li>
 *   <li>⚠ 작업 안에서 긴 DB 트랜잭션을 열지 말 것 (스트림 내내 커넥션 점유)</li>
 * </ul>
 * 스트림 시작 전 에러(@Valid, 권한)는 일반 ApiResponse JSON 으로 응답된다.
 */
@Slf4j
public final class SseStream {

    /** 작업이 텍스트 조각을 보내는 통로. 스트림이 이미 닫혔으면 {@link StreamCancelledException} */
    @FunctionalInterface
    public interface StreamWriter {
        void delta(String text);
    }

    /** 별도 스레드에서 실행될 스트림 작업 */
    @FunctionalInterface
    public interface StreamTask {
        void run(StreamWriter out) throws Exception;
    }

    private record Settings(TaskExecutor executor, Duration timeout, Duration heartbeat) {
    }

    private static volatile Settings settings;

    private SseStream() {
    }

    /** 애플리케이션 시작 시 {@link SseStreamInitializer} 가 호출 */
    static void configure(TaskExecutor executor, AppProperties.Stream config) {
        settings = new Settings(executor, config.timeout(), config.heartbeat());
    }

    public static SseEmitter stream(StreamTask task) {
        Settings s = settings;
        if (s == null) {
            throw new IllegalStateException("SseStream 이 초기화되지 않았습니다 (SseStreamInitializer bean 필요)");
        }
        SseEmitter emitter = new SseEmitter(s.timeout().toMillis());
        SseStreamSession session = new SseStreamSession(new EmitterSink(emitter), MDC.get(MdcKeys.TRACE_ID));
        emitter.onTimeout(() -> {
            log.warn("[Stream] timeout after {}", s.timeout());
            session.timeout();
        });
        emitter.onError(e -> session.markClosed());
        emitter.onCompletion(session::markClosed);
        disableBuffering();

        // executor 의 MdcTaskDecorator 가 MDC 를, DelegatingSecurityContextRunnable 이 로그인 사용자를 넘긴다
        s.executor().execute(new DelegatingSecurityContextRunnable(() -> run(task, session),
                SecurityContextHolder.getContext()));
        s.executor().execute(() -> heartbeat(session, s.heartbeat()));
        return emitter;
    }

    private static void run(StreamTask task, SseStreamSession session) {
        try {
            task.run(session);
            session.finish();
        } catch (StreamCancelledException e) {
            log.info("[Stream] stopped: {}", e.getMessage());
        } catch (BusinessException e) {
            ErrorCode code = e.getErrorCode();
            if (code.status().is5xxServerError()) {
                log.error("[Stream] business error code={} message={}", code.code(), e.getMessage(), e);
            } else {
                log.warn("[Stream] business error code={} message={}", code.code(), e.getMessage());
            }
            session.fail(code, e.getMessage());
        } catch (Exception e) {
            log.error("[Stream] unexpected error", e);
            session.fail(CommonErrorCode.INTERNAL_ERROR, CommonErrorCode.INTERNAL_ERROR.message());
        }
    }

    private static void heartbeat(SseStreamSession session, Duration interval) {
        try {
            while (!session.awaitClosed(interval)) {
                session.ping();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** nginx 등 프록시가 응답을 모았다가 보내지 않도록 */
    private static void disableBuffering() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletResponse response = attrs.getResponse();
            if (response != null) {
                response.setHeader("X-Accel-Buffering", "no");
                response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache");
            }
        }
    }

    private record EmitterSink(SseEmitter emitter) implements SseStreamSession.Sink {

        @Override
        public void event(String name, Object data) throws IOException {
            emitter.send(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
        }

        @Override
        public void comment(String text) throws IOException {
            emitter.send(SseEmitter.event().comment(text));
        }

        @Override
        public void complete() {
            emitter.complete();
        }
    }
}
```

`SseStreamInitializer.java`:
```java
package com.project.template.common.api;

import com.project.template.config.properties.AppProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;

/** {@link SseStream#stream} 이 static 으로 쓸 executor(가상 스레드, MDC 전파)와 설정을 주입 */
@Component
class SseStreamInitializer {

    SseStreamInitializer(@Qualifier("applicationTaskExecutor") TaskExecutor executor, AppProperties properties) {
        SseStream.configure(executor, properties.stream());
    }
}
```

- [ ] **Step 6: 샘플 DTO · 서비스 · 컨트롤러**

`ChatRequest.java`:
```java
package com.project.template.sample.assistant.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChatRequest(
        @NotBlank @Size(max = 4000) String prompt) {
}
```

`AssistantService.java`:
```java
package com.project.template.sample.assistant.service;

import java.util.function.Consumer;

import com.project.template.sample.assistant.generator.AssistantTextGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * [샘플] AI 답변.
 * DB 트랜잭션을 걸지 않는다: 스트림이 수 분 이어질 수 있어 커넥션을 잡고 있으면 풀이 고갈된다.
 * (이력 저장 등은 생성 전/후에 짧은 트랜잭션으로 따로 처리)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AssistantService {

    private final AssistantTextGenerator generator;

    public void answer(String prompt, Consumer<String> onToken) {
        log.info("[Assistant] answer promptLength={}", prompt.length());   // 질문 내용은 개인정보가 섞일 수 있어 남기지 않는다
        generator.generate(prompt, onToken);
    }
}
```

`AssistantController.java`:
```java
package com.project.template.sample.assistant.web;

import static com.project.template.common.api.SseStream.stream;

import com.project.template.sample.assistant.dto.ChatRequest;
import com.project.template.sample.assistant.service.AssistantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * [샘플] 스트림 응답(SSE) 컨트롤러 표준 형태: {@code return stream(out -> ... out.delta(text));}
 */
@Tag(name = "Assistant (sample)", description = "스트림 응답 샘플 - 실제 프로젝트에서 복사 후 삭제")
@RestController
@RequestMapping("/api/assistant")
@RequiredArgsConstructor
public class AssistantController {

    private final AssistantService assistantService;

    @Operation(summary = "AI 답변 스트림 (SSE: delta… → done | error)")
    @PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chat(@Valid @RequestBody ChatRequest request) {
        return stream(out -> assistantService.answer(request.prompt(), out::delta));
    }
}
```

- [ ] **Step 7: 통합 테스트 통과 확인**

Run: `cd backend && ./gradlew test --tests 'com.project.template.sample.assistant.*'`
Expected: PASS (통합 8 + 단위 3)

`asyncDispatchIsNotBlockedBySecurity` 또는 다른 스트림 테스트가 403 / `A100` / `AccessDeniedException` 로그로 실패하면 **그때만** Step 8 을 한다. 통과하면 Step 8 은 건너뛴다(최초 요청의 인증 정보가 async 재디스패치에도 유지되는 것). 그 외 이유의 실패는 systematic-debugging 으로 원인부터 찾는다.

- [ ] **Step 8 (조건부): async dispatch 허용**

`SecurityConfig.java` — `authorizeHttpRequests` 의 첫 줄로 추가하고 `import jakarta.servlet.DispatcherType;`:
```java
                .authorizeHttpRequests(auth -> auth
                        // 스트림(SSE) 비동기 재디스패치: 최초 요청에서 이미 인증/인가를 통과했다
                        .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
```
Run: `cd backend && ./gradlew test --tests 'com.project.template.sample.assistant.*' --tests 'com.project.template.security.*'`
Expected: PASS (`withoutToken_returns401ApiResponse` 가 계속 통과 = 최초 요청 인증은 그대로)

- [ ] **Step 9: 응답 규칙 테스트가 새 반환 타입을 잡는지 확인**

Run: `cd backend && ./gradlew test --tests 'com.project.template.common.api.ControllerResponseConventionTest'`
Expected: FAIL — `AssistantController#chat → org.springframework.web.servlet.mvc.method.annotation.SseEmitter`

- [ ] **Step 10: `SseEmitter` 허용**

`ControllerResponseConventionTest.java`:
- import 추가: `import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;`
- 클래스 javadoc 의 `<ul>` 에 항목 추가: `<li>{@code SseEmitter} — 스트림 응답 (SseStream.stream(...))</li>`
- `isAllowed` 첫 조건을 교체:
```java
        if (returnType == ApiResponse.class || returnType == SseEmitter.class) {
            return true;
        }
```
Run: `cd backend && ./gradlew test --tests 'com.project.template.common.api.ControllerResponseConventionTest'`
Expected: PASS

- [ ] **Step 11: 백엔드 전체 빌드**

Run: `cd backend && ./gradlew build`
Expected: BUILD SUCCESSFUL (기존 테스트 포함 전부 통과)

- [ ] **Step 12: Commit**

```bash
git add backend/src/main/java/com/project/template/common/api backend/src/main/java/com/project/template/config/properties/AppProperties.java \
        backend/src/main/resources/application.yml backend/src/main/java/com/project/template/sample/assistant \
        backend/src/test/java/com/project/template/sample/assistant backend/src/test/java/com/project/template/common \
        backend/src/main/java/com/project/template/security/SecurityConfig.java
git commit -m "Add SseStream.stream() helper and sample assistant chat endpoint

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```
(SecurityConfig 를 수정하지 않았으면 경로에서 빼도 된다 — 변경 없는 파일은 add 해도 무해)

---

### Task 3: 요청 로그 필터가 스트림을 버퍼링하지 않게

**Files:**
- Modify: `backend/src/main/java/com/project/template/common/logging/RequestLoggingFilter.java`
- Test: `backend/src/test/java/com/project/template/common/logging/RequestLoggingFilterTest.java`

**Interfaces:**
- Consumes: Task 2 의 9인자 `AppProperties` 생성자
- Produces: 없음 (동작 변경만)

`REQUEST_LOG_INCLUDE_BODY=true` + DEBUG 면 응답을 `ContentCachingResponseWrapper` 로 감싸 끝날 때까지 모은다 → SSE 가 한 번에 나간다.

- [ ] **Step 1: 실패하는 테스트 작성**

```java
package com.project.template.common.logging;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.project.template.config.properties.AppProperties;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.util.ContentCachingResponseWrapper;

class RequestLoggingFilterTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(RequestLoggingFilter.class);
    private Level previousLevel;

    @BeforeEach
    void enableBodyLogging() {
        previousLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);   // body 캡처는 DEBUG 일 때만 동작
    }

    @AfterEach
    void restore() {
        logger.setLevel(previousLevel);
    }

    /** include-body=true 필터를 통과시켜 다음 체인이 받은 response 를 돌려준다 */
    private ServletResponse responseSeenByChain(MockHttpServletRequest request) throws Exception {
        RequestLoggingFilter filter = new RequestLoggingFilter(new AppProperties(null, null, null, null,
                new AppProperties.RequestLog(true, true, 2048), null, null, null, null));
        AtomicReference<ServletResponse> seen = new AtomicReference<>();
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> seen.set(res));
        return seen.get();
    }

    @Test
    void jsonRequest_responseBodyIsCaptured() throws Exception {
        // 기준선: 이 설정에서 일반 JSON 요청은 캡처된다 (아래 테스트가 의미 있음을 보장)
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/notices");
        request.setContentType("application/json");

        assertThat(responseSeenByChain(request)).isInstanceOf(ContentCachingResponseWrapper.class);
    }

    @Test
    void eventStreamRequest_isNotBuffered() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/assistant/chat");
        request.setContentType("application/json");
        request.addHeader("Accept", "text/event-stream, application/json");

        assertThat(responseSeenByChain(request)).isNotInstanceOf(ContentCachingResponseWrapper.class);
    }
}
```

- [ ] **Step 2: 실패 확인**

Run: `cd backend && ./gradlew test --tests 'com.project.template.common.logging.RequestLoggingFilterTest'`
Expected: `jsonRequest_responseBodyIsCaptured` PASS, `eventStreamRequest_isNotBuffered` FAIL (`Expecting actual not to be an instance of ContentCachingResponseWrapper`)

- [ ] **Step 3: 구현**

`RequestLoggingFilter.java`:
- import 추가: `import org.springframework.http.HttpHeaders;`
- 클래스 javadoc 목록에 추가: ` * - SSE 스트림(Accept: text/event-stream)은 body 를 캐싱하지 않는다 (캐싱하면 스트림이 끝날 때 한 번에 나감)`
- `captureBody` 조건 교체:
```java
        boolean captureBody = props.includeBody() && log.isDebugEnabled()
                && isJson(request.getContentType()) && !isBinaryEndpoint(request.getRequestURI())
                && !isEventStream(request);
```
- `isBinaryEndpoint` 아래에 추가:
```java
    /** SSE 는 응답을 모으면 실시간 전송이 깨진다 */
    private static boolean isEventStream(HttpServletRequest request) {
        String accept = request.getHeader(HttpHeaders.ACCEPT);
        return accept != null && accept.contains(MediaType.TEXT_EVENT_STREAM_VALUE);
    }
```

- [ ] **Step 4: 통과 확인**

Run: `cd backend && ./gradlew test --tests 'com.project.template.common.logging.RequestLoggingFilterTest'`
Expected: PASS (2 tests)

- [ ] **Step 5: Commit**

```bash
git add backend/src/main/java/com/project/template/common/logging/RequestLoggingFilter.java \
        backend/src/test/java/com/project/template/common/logging/RequestLoggingFilterTest.java
git commit -m "Skip response body capture for SSE requests in request logging

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 4: 프론트 스트림 클라이언트 `streamSse`

**Files:**
- Create: `frontend/src/test/sse.ts`
- Create: `frontend/src/shared/api/stream.ts`
- Test: `frontend/src/shared/api/stream.test.ts`

**Interfaces:**
- Consumes: `refreshAccessToken()` (`@/shared/api/client`), `ApiError`/`ApiResponse` (`@/shared/api/types`), `useAuthStore`, `newTraceId`, `env.apiBaseUrl`
- Produces:
  - `export async function streamSse(path: string, body: unknown, options: StreamOptions): Promise<void>`
  - `export interface StreamOptions { onDelta: (text: string) => void; signal?: AbortSignal }`
  - `export const STREAM_INTERRUPTED = 'STREAM_INTERRUPTED'`
  - 테스트 헬퍼 `@/test/sse`: `sseEvent(event: string, data: unknown): string`, `sseResponse(chunks: Array<string | Uint8Array>): HttpResponse`, `controlledSse(): { response(): HttpResponse; push(chunk: string): void; close(): void }`
  - abort 시 reject 되는 에러의 `name === 'AbortError'`

- [ ] **Step 1: MSW SSE 테스트 헬퍼 작성**

`frontend/src/test/sse.ts`:
```ts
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
```

- [ ] **Step 2: 실패하는 테스트 작성**

`frontend/src/shared/api/stream.test.ts`:
```ts
import { http as mock, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it } from 'vitest'
import { waitFor } from '@testing-library/react'
import { useAuthStore } from '@/features/auth/authStore'
import { testUser } from '@/test/render'
import { fail, ok, server } from '@/test/server'
import { controlledSse, sseEvent, sseResponse } from '@/test/sse'
import { STREAM_INTERRUPTED, streamSse } from './stream'
import { ApiError } from './types'

const PATH = '/api/assistant/chat'

/** 주어진 조각으로 응답하는 서버에서 delta 를 모은다 */
async function collect(chunks: Array<string | Uint8Array>) {
  server.use(mock.post(PATH, () => sseResponse(chunks)))
  const deltas: string[] = []
  await streamSse(PATH, { prompt: 'q' }, { onDelta: (t) => deltas.push(t) })
  return deltas
}

/** reject 되어야 하는 호출의 에러를 꺼낸다 */
async function errorOf(promise: Promise<unknown>): Promise<unknown> {
  try {
    await promise
  } catch (e) {
    return e
  }
  throw new Error('expected the stream to reject')
}

const chars = (s: string) => Array.from(s)

describe('streamSse', () => {
  beforeEach(() => useAuthStore.getState().setSession('token-1', testUser))

  it('sends auth, trace and accept headers with a JSON body, and resolves on done', async () => {
    let headers!: Headers
    let body: unknown
    server.use(
      mock.post(PATH, async ({ request }) => {
        headers = request.headers
        body = await request.json()
        return sseResponse([sseEvent('delta', { text: '안녕' }), sseEvent('done', { traceId: 't' })])
      }),
    )
    const deltas: string[] = []

    await streamSse(PATH, { prompt: '질문' }, { onDelta: (t) => deltas.push(t) })

    expect(deltas).toEqual(['안녕'])
    expect(body).toEqual({ prompt: '질문' })
    expect(headers.get('authorization')).toBe('Bearer token-1')
    expect(headers.get('accept')).toBe('text/event-stream, application/json')
    expect(headers.get('content-type')).toBe('application/json')
    expect(headers.get('x-trace-id')).toMatch(/^[a-f0-9]{16}$/)
  })

  it('parses events split at every character boundary', async () => {
    const all = sseEvent('delta', { text: 'A' }) + sseEvent('delta', { text: 'B' }) + sseEvent('done', {})
    expect(await collect(chars(all))).toEqual(['A', 'B'])
  })

  it('parses several events arriving in one chunk', async () => {
    const all = sseEvent('delta', { text: 'A' }) + sseEvent('delta', { text: 'B' }) + sseEvent('done', {})
    expect(await collect([all])).toEqual(['A', 'B'])
  })

  it('decodes Korean characters split across byte chunks', async () => {
    const bytes = new TextEncoder().encode(sseEvent('delta', { text: '한글' }) + sseEvent('done', {}))
    // 1바이트씩 → '한'(UTF-8 3바이트)이 여러 조각에 걸친다
    expect(await collect(Array.from(bytes, (b) => Uint8Array.of(b)))).toEqual(['한글'])
  })

  it('ignores ping comments, accepts "field: value" spacing and CRLF, joins multi-line data', async () => {
    const deltas = await collect([
      ':ping\n\n',
      ': ping\n\n',
      'event: delta\r\ndata: {"text":"공백"}\r\n\r\n',
      'event:delta\ndata:{"text":\ndata:"여러 줄"}\n\n',
      sseEvent('done', {}),
    ])
    expect(deltas).toEqual(['공백', '여러 줄'])
  })

  it('rejects with the error event as ApiError after delivering earlier deltas', async () => {
    server.use(
      mock.post(PATH, () =>
        sseResponse([
          sseEvent('delta', { text: '부분' }),
          sseEvent('error', { code: 'C999', message: '일시적인 오류가 발생했습니다.', traceId: 'err-1' }),
        ]),
      ),
    )
    const deltas: string[] = []

    const error = await errorOf(streamSse(PATH, {}, { onDelta: (t) => deltas.push(t) }))

    expect(deltas).toEqual(['부분'])
    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ code: 'C999', message: '일시적인 오류가 발생했습니다.', traceId: 'err-1' })
  })

  it('rejects with STREAM_INTERRUPTED when the body ends without done or error', async () => {
    server.use(mock.post(PATH, () => sseResponse([sseEvent('delta', { text: '부분' })])))

    const error = await errorOf(streamSse(PATH, {}, { onDelta: () => {} }))

    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ code: STREAM_INTERRUPTED, message: '응답이 중간에 끊겼습니다.', traceId: 'sse-trace' })
  })

  it('refreshes the token once on 401 before streaming and retries', async () => {
    useAuthStore.getState().setSession('expired', testUser)
    let refreshCalls = 0
    server.use(
      mock.post(PATH, ({ request }) =>
        request.headers.get('authorization') === 'Bearer fresh'
          ? sseResponse([sseEvent('delta', { text: 'ok' }), sseEvent('done', {})])
          : fail(401, 'A002', '인증이 만료되었습니다.'),
      ),
      mock.post('/api/auth/refresh', () => {
        refreshCalls++
        return ok({ accessToken: 'fresh', expiresIn: 1800, user: testUser })
      }),
    )
    const deltas: string[] = []

    await streamSse(PATH, {}, { onDelta: (t) => deltas.push(t) })

    expect(deltas).toEqual(['ok'])
    expect(refreshCalls).toBe(1)
    expect(useAuthStore.getState().accessToken).toBe('fresh')
  })

  it('does not retry more than once when 401 persists after refresh', async () => {
    let streamCalls = 0
    let refreshCalls = 0
    server.use(
      mock.post(PATH, () => {
        streamCalls++
        return fail(401, 'A001', '인증이 필요합니다.')
      }),
      mock.post('/api/auth/refresh', () => {
        refreshCalls++
        return ok({ accessToken: 'fresh', expiresIn: 1800, user: testUser })
      }),
    )

    const error = await errorOf(streamSse(PATH, {}, { onDelta: () => {} }))

    expect(error).toMatchObject({ status: 401, code: 'A001' })
    expect(streamCalls).toBe(2)
    expect(refreshCalls).toBe(1)
  })

  it('clears the session when refresh fails', async () => {
    server.use(
      mock.post(PATH, () => fail(401, 'A002', '인증이 만료되었습니다.')),
      mock.post('/api/auth/refresh', () => fail(401, 'A004', '다시 로그인해 주세요.')),
    )

    const error = await errorOf(streamSse(PATH, {}, { onDelta: () => {} }))

    expect(error).toMatchObject({ code: 'A004' })
    expect(useAuthStore.getState().status).toBe('anonymous')
  })

  it('maps a pre-stream 400 ApiResponse to ApiError with fieldErrors', async () => {
    server.use(
      mock.post(PATH, () =>
        fail(400, 'C001', '입력값이 올바르지 않습니다.', [{ field: 'prompt', reason: '공백일 수 없습니다' }]),
      ),
    )

    const error = await errorOf(streamSse(PATH, {}, { onDelta: () => {} }))

    expect(error).toMatchObject({ status: 400, code: 'C001', traceId: 'err-trace' })
    expect((error as ApiError).fieldErrors).toEqual([{ field: 'prompt', reason: '공백일 수 없습니다' }])
  })

  it('maps a non-JSON error response (e.g. proxy 502 page) to HTTP_502', async () => {
    server.use(
      mock.post(
        PATH,
        () => new HttpResponse('<html>Bad Gateway</html>', { status: 502, headers: { 'Content-Type': 'text/html' } }),
      ),
    )

    expect(await errorOf(streamSse(PATH, {}, { onDelta: () => {} }))).toMatchObject({ status: 502, code: 'HTTP_502' })
  })

  it('rejects with NETWORK when the server cannot be reached', async () => {
    server.use(mock.post(PATH, () => HttpResponse.error()))

    expect(await errorOf(streamSse(PATH, {}, { onDelta: () => {} }))).toMatchObject({ code: 'NETWORK' })
  })

  it('rejects with AbortError and closes the request when aborted mid-stream', async () => {
    const sse = controlledSse()
    let serverSawAbort = false
    server.use(
      mock.post(PATH, ({ request }) => {
        request.signal.addEventListener('abort', () => {
          serverSawAbort = true
        })
        return sse.response()
      }),
    )
    const controller = new AbortController()
    const deltas: string[] = []
    const promise = streamSse(PATH, {}, { onDelta: (t) => deltas.push(t), signal: controller.signal })

    sse.push(sseEvent('delta', { text: '첫' }))
    await waitFor(() => expect(deltas).toEqual(['첫']))
    controller.abort()

    expect(await errorOf(promise)).toMatchObject({ name: 'AbortError' })
    await waitFor(() => expect(serverSawAbort).toBe(true))
  })
})
```

- [ ] **Step 3: 실패 확인**

Run: `cd frontend && npx vitest run src/shared/api/stream.test.ts`
Expected: FAIL — `Failed to resolve import "./stream"`

- [ ] **Step 4: `stream.ts` 구현**

```ts
import { env } from '@/shared/config/env'
import { newTraceId } from '@/shared/lib/utils'
import { useAuthStore } from '@/features/auth/authStore'
import { refreshAccessToken } from './client'
import { ApiError, type ApiResponse } from './types'

/**
 * 스트림 응답(SSE) 클라이언트 - 백엔드 `SseStream.stream(...)` 과 짝.
 *
 *   await streamSse('/api/assistant/chat', { prompt }, { onDelta: (text) => ..., signal })
 *
 * 이벤트 계약: delta {text} … → done {traceId} | error {code, message, traceId}
 * - axios 는 브라우저에서 응답 본문을 스트림으로 읽을 수 없고, EventSource 는 Authorization 헤더·POST 를 못 쓴다 → fetch
 * - 시작 전 401 → refresh 후 1회 재시도 (axios 클라이언트와 같은 동작)
 * - 실패는 모두 ApiError: error 이벤트 / 시작 전 에러 응답 / NETWORK / STREAM_INTERRUPTED(중간에 끊김)
 * - signal 로 중지하면 AbortError 를 그대로 던진다
 * 화면에서는 보통 `useSseStream` 훅을 쓴다.
 */
export interface StreamOptions {
  /** 텍스트 조각이 도착할 때마다 호출 */
  onDelta: (text: string) => void
  /** 중지용 (AbortController.signal) */
  signal?: AbortSignal
}

export const STREAM_INTERRUPTED = 'STREAM_INTERRUPTED'

interface SseEvent {
  event: string
  data: string
}

export async function streamSse(path: string, body: unknown, { onDelta, signal }: StreamOptions): Promise<void> {
  let res = await send(path, body, signal)
  if (res.status === 401) {
    await refreshAccessToken() // 실패하면 세션 정리 후 ApiError 로 reject
    res = await send(path, body, signal)
  }
  if (!res.ok || !res.body) {
    throw await errorFromResponse(res)
  }

  const traceId = res.headers.get('x-trace-id') ?? undefined
  try {
    for await (const { event, data } of readEvents(res.body)) {
      if (event === 'delta') {
        onDelta((JSON.parse(data) as { text: string }).text)
      } else if (event === 'done') {
        return
      } else if (event === 'error') {
        const e = JSON.parse(data) as { code: string; message: string; traceId?: string }
        throw new ApiError({ status: res.status, code: e.code, message: e.message, traceId: e.traceId ?? traceId })
      }
    }
  } catch (e) {
    if (e instanceof ApiError || isAbortError(e)) throw e
    // 그 외(받는 중 연결 끊김, 깨진 데이터)는 아래 '중간에 끊김' 으로
  }
  throw new ApiError({ status: res.status, code: STREAM_INTERRUPTED, message: '응답이 중간에 끊겼습니다.', traceId })
}

async function send(path: string, body: unknown, signal?: AbortSignal): Promise<Response> {
  const token = useAuthStore.getState().accessToken
  try {
    return await fetch(new URL(env.apiBaseUrl + path, window.location.href), {
      method: 'POST',
      credentials: 'include',
      headers: {
        'Content-Type': 'application/json',
        // 시작 전 에러(400/401)는 JSON ApiResponse 로 오므로 함께 허용
        Accept: 'text/event-stream, application/json',
        'X-Trace-Id': newTraceId(),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: JSON.stringify(body),
      signal,
    })
  } catch (e) {
    if (isAbortError(e)) throw e
    throw new ApiError({ status: 0, code: 'NETWORK', message: '서버에 연결할 수 없습니다.' })
  }
}

async function errorFromResponse(res: Response): Promise<ApiError> {
  const headerTraceId = res.headers.get('x-trace-id') ?? undefined
  try {
    const body = (await res.json()) as ApiResponse<unknown>
    if (body.error) {
      return new ApiError({
        status: res.status,
        code: body.error.code,
        message: body.error.message,
        traceId: body.traceId ?? headerTraceId,
        fieldErrors: body.error.fieldErrors,
      })
    }
  } catch {
    /* JSON 이 아님 (프록시 502 HTML 등) */
  }
  return new ApiError({
    status: res.status,
    code: `HTTP_${res.status}`,
    message: '요청 처리 중 오류가 발생했습니다.',
    traceId: headerTraceId,
  })
}

/**
 * SSE 본문을 이벤트 단위로 읽는다. 바이트(한글)·줄·이벤트 경계가 조각 사이에 걸쳐도 된다.
 * 줄바꿈은 \n 과 \r\n 을 지원 (Spring 은 \n).
 */
async function* readEvents(stream: ReadableStream<Uint8Array>): AsyncGenerator<SseEvent> {
  const reader = stream.getReader()
  const decoder = new TextDecoder() // stream: true → 멀티바이트 문자가 잘려도 다음 조각과 합쳐 해석
  let buffer = ''
  let event = 'message'
  let data: string[] = []
  try {
    for (;;) {
      const { value, done } = await reader.read()
      buffer += done ? decoder.decode() : decoder.decode(value, { stream: true })
      let newline: number
      while ((newline = buffer.indexOf('\n')) >= 0) {
        const line = buffer.slice(0, newline).replace(/\r$/, '')
        buffer = buffer.slice(newline + 1)
        if (line === '') {
          if (data.length > 0) yield { event, data: data.join('\n') }
          event = 'message'
          data = []
        } else if (!line.startsWith(':')) {
          // ':' 로 시작하는 줄은 주석(ping)
          const colon = line.indexOf(':')
          const field = colon < 0 ? line : line.slice(0, colon)
          const fieldValue = colon < 0 ? '' : line.slice(colon + 1).replace(/^ /, '')
          if (field === 'event') event = fieldValue
          else if (field === 'data') data.push(fieldValue)
        }
      }
      if (done) return
    }
  } finally {
    // done 이벤트로 일찍 끝나거나 에러가 나도 연결을 닫는다
    void reader.cancel().catch(() => undefined)
  }
}

function isAbortError(e: unknown): boolean {
  return typeof e === 'object' && e !== null && (e as { name?: unknown }).name === 'AbortError'
}
```

- [ ] **Step 5: 통과 확인**

Run: `cd frontend && npx vitest run src/shared/api/stream.test.ts`
Expected: PASS (14 tests)

- [ ] **Step 6: 변이 확인**

`decoder.decode(value, { stream: true })` 를 임시로 `decoder.decode(value)` 로 바꿈 → `decodes Korean characters…` FAIL 확인 → 원복.
`if (res.status === 401) {` 블록 안의 `res = await send(path, body, signal)` 줄을 임시 삭제 → `refreshes the token once…` FAIL 확인 → 원복.

- [ ] **Step 7: 타입·린트**

Run: `cd frontend && npm run typecheck && npm run lint`
Expected: 에러 0

- [ ] **Step 8: Commit**

```bash
git add frontend/src/test/sse.ts frontend/src/shared/api/stream.ts frontend/src/shared/api/stream.test.ts
git commit -m "Add fetch-based SSE stream client with MSW test helpers

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 5: 화면 상태 훅 `useSseStream`

**Files:**
- Create: `frontend/src/shared/hooks/useSseStream.ts`
- Test: `frontend/src/shared/hooks/useSseStream.test.ts`

**Interfaces:**
- Consumes: Task 4 `streamSse`, `@/test/sse` 헬퍼; `toApiError` (`@/shared/api/client`)
- Produces:
  - `export type StreamStatus = 'idle' | 'streaming' | 'done' | 'error' | 'stopped'`
  - `export function useSseStream(): { text: string; status: StreamStatus; error: ApiError | null; start: (path: string, body: unknown) => Promise<void>; stop: () => void }`

- [ ] **Step 1: 실패하는 테스트 작성**

```ts
import { act, renderHook, waitFor } from '@testing-library/react'
import { http as mock } from 'msw'
import { beforeEach, describe, expect, it } from 'vitest'
import { useAuthStore } from '@/features/auth/authStore'
import { testUser } from '@/test/render'
import { server } from '@/test/server'
import { controlledSse, sseEvent, sseResponse } from '@/test/sse'
import { useSseStream } from './useSseStream'

const PATH = '/api/assistant/chat'

/** 열린 채로 유지되는 스트림 + 서버가 요청을 받았는지 / 중지(abort)를 받았는지 기록 */
function holdOpenStream() {
  const sse = controlledSse()
  const seen = { started: false, aborted: false }
  server.use(
    mock.post(PATH, ({ request }) => {
      seen.started = true
      request.signal.addEventListener('abort', () => {
        seen.aborted = true
      })
      return sse.response()
    }),
  )
  return { sse, seen }
}

describe('useSseStream', () => {
  beforeEach(() => useAuthStore.getState().setSession('token', testUser))

  it('appends deltas while streaming and finishes with done', async () => {
    const { sse } = holdOpenStream()
    const { result } = renderHook(() => useSseStream())
    expect(result.current.status).toBe('idle')

    act(() => {
      void result.current.start(PATH, { prompt: 'q' })
    })
    sse.push(sseEvent('delta', { text: '안녕' }))
    await waitFor(() => expect(result.current.text).toBe('안녕'))
    expect(result.current.status).toBe('streaming')

    sse.push(sseEvent('delta', { text: '하세요' }) + sseEvent('done', {}))
    await waitFor(() => expect(result.current.status).toBe('done'))
    expect(result.current.text).toBe('안녕하세요')
    expect(result.current.error).toBeNull()
  })

  it('keeps partial text and exposes the ApiError on an error event', async () => {
    server.use(
      mock.post(PATH, () =>
        sseResponse([
          sseEvent('delta', { text: '부분' }),
          sseEvent('error', { code: 'C999', message: '일시적인 오류', traceId: 'err-1' }),
        ]),
      ),
    )
    const { result } = renderHook(() => useSseStream())

    act(() => {
      void result.current.start(PATH, {})
    })

    await waitFor(() => expect(result.current.status).toBe('error'))
    expect(result.current.text).toBe('부분')
    expect(result.current.error).toMatchObject({ code: 'C999', traceId: 'err-1' })
  })

  it('stop() aborts the request, marks stopped and keeps the text', async () => {
    const { sse, seen } = holdOpenStream()
    const { result } = renderHook(() => useSseStream())
    act(() => {
      void result.current.start(PATH, {})
    })
    sse.push(sseEvent('delta', { text: '첫' }))
    await waitFor(() => expect(result.current.text).toBe('첫'))

    act(() => result.current.stop())

    expect(result.current.status).toBe('stopped')
    await waitFor(() => expect(seen.aborted).toBe(true))
    // 중지로 생긴 AbortError 가 에러 상태로 바뀌지 않는다
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(result.current.status).toBe('stopped')
    expect(result.current.error).toBeNull()
    expect(result.current.text).toBe('첫')
  })

  it('start() while streaming aborts the previous stream and starts fresh', async () => {
    const first = controlledSse()
    let firstAborted = false
    server.use(
      mock.post(
        PATH,
        ({ request }) => {
          request.signal.addEventListener('abort', () => {
            firstAborted = true
          })
          return first.response()
        },
        { once: true },
      ),
      mock.post(PATH, () => sseResponse([sseEvent('delta', { text: '두번째' }), sseEvent('done', {})])),
    )
    const { result } = renderHook(() => useSseStream())
    act(() => {
      void result.current.start(PATH, { prompt: '1' })
    })
    first.push(sseEvent('delta', { text: '첫번째' }))
    await waitFor(() => expect(result.current.text).toBe('첫번째'))

    act(() => {
      void result.current.start(PATH, { prompt: '2' })
    })

    await waitFor(() => expect(result.current.status).toBe('done'))
    expect(result.current.text).toBe('두번째')
    await waitFor(() => expect(firstAborted).toBe(true))
  })

  it('aborts the stream on unmount', async () => {
    const { seen } = holdOpenStream()
    const { result, unmount } = renderHook(() => useSseStream())
    act(() => {
      void result.current.start(PATH, {})
    })
    await waitFor(() => expect(seen.started).toBe(true))

    unmount()

    await waitFor(() => expect(seen.aborted).toBe(true))
  })
})
```

- [ ] **Step 2: 실패 확인**

Run: `cd frontend && npx vitest run src/shared/hooks/useSseStream.test.ts`
Expected: FAIL — `Failed to resolve import "./useSseStream"`

- [ ] **Step 3: 구현**

```ts
import { useCallback, useEffect, useRef, useState } from 'react'
import { toApiError } from '@/shared/api/client'
import { streamSse } from '@/shared/api/stream'
import type { ApiError } from '@/shared/api/types'

export type StreamStatus = 'idle' | 'streaming' | 'done' | 'error' | 'stopped'

/**
 * 스트림 응답(SSE)을 화면 상태로 관리한다.
 *
 *   const { text, status, error, start, stop } = useSseStream()
 *   start('/api/assistant/chat', { prompt })
 *
 * - start: 진행 중 스트림이 있으면 중지하고 새로 시작 (text 초기화)
 * - stop: 중지 → status 'stopped' (받은 text 는 유지)
 * - 화면을 떠나면(언마운트) 자동 중지 → 서버도 생성을 멈춘다
 * 스트림은 캐시할 서버 상태가 아니라 사용자 동작이므로 TanStack Query 대신 이 훅을 쓴다.
 */
export function useSseStream() {
  const [text, setText] = useState('')
  const [status, setStatus] = useState<StreamStatus>('idle')
  const [error, setError] = useState<ApiError | null>(null)
  const controllerRef = useRef<AbortController | null>(null)

  const stop = useCallback(() => {
    if (!controllerRef.current) return
    controllerRef.current.abort()
    controllerRef.current = null
    setStatus('stopped')
  }, [])

  const start = useCallback(async (path: string, body: unknown) => {
    controllerRef.current?.abort()
    const controller = new AbortController()
    controllerRef.current = controller
    const isCurrent = () => controllerRef.current === controller

    setText('')
    setError(null)
    setStatus('streaming')
    try {
      await streamSse(path, body, {
        signal: controller.signal,
        onDelta: (delta) => {
          if (isCurrent()) setText((prev) => prev + delta)
        },
      })
      if (isCurrent()) setStatus('done')
    } catch (e) {
      // 중지(stop/새 start/언마운트)로 생긴 AbortError 는 이미 상태가 정리됨
      if (controller.signal.aborted || !isCurrent()) return
      setError(toApiError(e))
      setStatus('error')
    } finally {
      if (isCurrent()) controllerRef.current = null
    }
  }, [])

  // 화면을 떠나면 진행 중 스트림 중지 (ref 객체를 잡아 두어 cleanup 시점의 current 를 읽는다)
  useEffect(() => {
    const ref = controllerRef
    return () => ref.current?.abort()
  }, [])

  return { text, status, error, start, stop }
}
```

- [ ] **Step 4: 통과 확인**

Run: `cd frontend && npx vitest run src/shared/hooks/useSseStream.test.ts`
Expected: PASS (5 tests)

- [ ] **Step 5: 변이 확인**

언마운트 `useEffect` 블록을 임시 삭제 → `aborts the stream on unmount` FAIL 확인 → 원복.
`onDelta` 의 `if (isCurrent())` 조건을 임시 삭제해도 통과할 수 있음(첫 스트림이 abort 후 조각을 더 보내지 않으므로) — 이 조건은 방어용이라 별도 테스트하지 않는다.

- [ ] **Step 6: Commit**

```bash
git add frontend/src/shared/hooks/useSseStream.ts frontend/src/shared/hooks/useSseStream.test.ts
git commit -m "Add useSseStream hook for streaming UI state

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 6: 샘플 화면 `AssistantPage` + 라우트·메뉴

**Files:**
- Create: `frontend/src/features/assistant/AssistantPage.tsx`
- Test: `frontend/src/features/assistant/AssistantPage.test.tsx`
- Modify: `frontend/src/app/router.tsx` (lazy import + `assistant` 라우트)
- Modify: `frontend/src/layouts/AppLayout.tsx` (`MENUS`, lucide `Bot` import)

**Interfaces:**
- Consumes: Task 5 `useSseStream`; `@/test/sse`; `PageHeader`, `FormField`, `Button`, `Card`/`CardContent`, `Textarea`(`@/shared/ui/input`)
- Produces: `export default function AssistantPage()` (route `/assistant`)

- [ ] **Step 1: 실패하는 테스트 작성**

```tsx
import { screen, waitFor } from '@testing-library/react'
import { http as mock } from 'msw'
import { beforeEach, describe, expect, it } from 'vitest'
import { useAuthStore } from '@/features/auth/authStore'
import { renderWithProviders, testUser } from '@/test/render'
import { fail, server } from '@/test/server'
import { controlledSse, sseEvent, sseResponse } from '@/test/sse'
import AssistantPage from './AssistantPage'

const PATH = '/api/assistant/chat'
const answer = () => screen.getByRole('region', { name: '답변' })

async function ask(user: ReturnType<typeof renderWithProviders>['user'], prompt: string) {
  await user.type(screen.getByLabelText(/질문/), prompt)
  await user.click(screen.getByRole('button', { name: '전송' }))
}

describe('AssistantPage', () => {
  beforeEach(() => useAuthStore.getState().setSession('token', testUser))

  it('shows the answer as it arrives and swaps 전송/중지 buttons', async () => {
    const sse = controlledSse()
    let body: unknown
    server.use(
      mock.post(PATH, async ({ request }) => {
        body = await request.json()
        return sse.response()
      }),
    )
    const { user } = renderWithProviders(<AssistantPage />)

    await ask(user, '  휴가 신청 방법  ')
    expect(await screen.findByRole('button', { name: '중지' })).toBeInTheDocument()

    sse.push(sseEvent('delta', { text: '먼저 ' }))
    await waitFor(() => expect(answer()).toHaveTextContent('먼저'))

    sse.push(sseEvent('delta', { text: '결재를 올리세요.' }) + sseEvent('done', {}))
    expect(await screen.findByRole('button', { name: '전송' })).toBeInTheDocument()
    expect(answer()).toHaveTextContent('먼저 결재를 올리세요.')
    expect(body).toEqual({ prompt: '휴가 신청 방법' })
  })

  it('stops generating on 중지 and keeps the partial answer', async () => {
    const sse = controlledSse()
    let aborted = false
    server.use(
      mock.post(PATH, ({ request }) => {
        request.signal.addEventListener('abort', () => {
          aborted = true
        })
        return sse.response()
      }),
    )
    const { user } = renderWithProviders(<AssistantPage />)
    await ask(user, '질문')
    sse.push(sseEvent('delta', { text: '부분 답변' }))
    await waitFor(() => expect(answer()).toHaveTextContent('부분 답변'))

    await user.click(screen.getByRole('button', { name: '중지' }))

    expect(screen.getByText('답변 생성을 중지했습니다.')).toBeInTheDocument()
    expect(answer()).toHaveTextContent('부분 답변')
    expect(screen.getByRole('button', { name: '전송' })).toBeInTheDocument()
    await waitFor(() => expect(aborted).toBe(true))
  })

  it('shows the error with its inquiry code below the partial answer', async () => {
    server.use(
      mock.post(PATH, () =>
        sseResponse([
          sseEvent('delta', { text: '부분' }),
          sseEvent('error', {
            code: 'C999',
            message: '일시적인 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.',
            traceId: 'err-1',
          }),
        ]),
      ),
    )
    const { user } = renderWithProviders(<AssistantPage />)

    await ask(user, '질문')

    expect(await screen.findByRole('alert')).toHaveTextContent(
      '일시적인 오류가 발생했습니다. 잠시 후 다시 시도해 주세요. (문의코드: err-1)',
    )
    expect(answer()).toHaveTextContent('부분')
  })

  it('validates a blank prompt on the client without calling the API', async () => {
    const { user } = renderWithProviders(<AssistantPage />)

    await ask(user, '   ')

    expect(await screen.findByText('질문을 입력하세요.')).toBeInTheDocument()
    // 핸들러를 등록하지 않았으므로 요청이 나갔다면 onUnhandledFrame: 'error' 로 실패한다
  })

  it('limits the prompt to 4000 characters (mirrors BE @Size)', async () => {
    const { user } = renderWithProviders(<AssistantPage />)
    await user.click(screen.getByLabelText(/질문/))
    await user.paste('가'.repeat(4001))
    await user.click(screen.getByRole('button', { name: '전송' }))

    expect(await screen.findByText('4000자 이내로 입력하세요.')).toBeInTheDocument()
  })

  it('maps server field errors onto the prompt field', async () => {
    server.use(
      mock.post(PATH, () =>
        fail(400, 'C001', '입력값이 올바르지 않습니다.', [{ field: 'prompt', reason: '금지어가 포함되어 있습니다.' }]),
      ),
    )
    const { user } = renderWithProviders(<AssistantPage />)

    await ask(user, '질문')

    expect(await screen.findByText('금지어가 포함되어 있습니다.')).toBeInTheDocument()
    expect(screen.getByLabelText(/질문/)).toHaveAttribute('aria-invalid', 'true')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })
})
```

- [ ] **Step 2: 실패 확인**

Run: `cd frontend && npx vitest run src/features/assistant`
Expected: FAIL — `Failed to resolve import "./AssistantPage"`

- [ ] **Step 3: 화면 구현**

`AssistantPage.tsx`:
```tsx
import { useEffect } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Send, Square } from 'lucide-react'
import { PageHeader } from '@/shared/components/PageHeader'
import { FormField } from '@/shared/components/FormField'
import { Button } from '@/shared/ui/button'
import { Card, CardContent } from '@/shared/ui/card'
import { Textarea } from '@/shared/ui/input'
import { useSseStream } from '@/shared/hooks/useSseStream'

const CHAT_PATH = '/api/assistant/chat'

/** BE ChatRequest(@NotBlank @Size(max = 4000)) 와 같은 규칙 */
const schema = z.object({
  prompt: z.string().trim().min(1, '질문을 입력하세요.').max(4000, '4000자 이내로 입력하세요.'),
})
type FormValues = z.infer<typeof schema>

/** [샘플] 스트림 응답(SSE) 화면: 답변이 만들어지는 대로 표시, 중지 가능 */
export default function AssistantPage() {
  const { text, status, error, start, stop } = useSseStream()
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors },
  } = useForm<FormValues>({ resolver: zodResolver(schema), defaultValues: { prompt: '' } })
  const streaming = status === 'streaming'

  // 서버 필드 검증 오류(시작 전 400)를 폼 필드에 매핑
  useEffect(() => {
    error?.fieldErrors
      .filter((fe) => fe.field === 'prompt')
      .forEach((fe) => setError('prompt', { message: fe.reason }))
  }, [error, setError])

  const onSubmit = (values: FormValues) => {
    void start(CHAT_PATH, { prompt: values.prompt })
  }

  return (
    <div className="mx-auto max-w-3xl">
      <PageHeader
        title="AI 어시스턴트"
        description="답변이 만들어지는 대로 보여주는 스트림 응답(SSE) 샘플입니다. 답변은 가짜 생성기가 만듭니다."
      />
      <Card>
        <CardContent className="grid gap-4 pt-6">
          <form onSubmit={handleSubmit(onSubmit)} className="grid gap-3">
            <FormField label="질문" htmlFor="prompt" error={errors.prompt?.message} required>
              <Textarea
                id="prompt"
                rows={4}
                placeholder="무엇이든 물어보세요."
                aria-invalid={!!errors.prompt}
                {...register('prompt')}
              />
            </FormField>
            <div className="flex justify-end">
              {streaming ? (
                <Button type="button" variant="outline" onClick={stop}>
                  <Square /> 중지
                </Button>
              ) : (
                <Button type="submit">
                  <Send /> 전송
                </Button>
              )}
            </div>
          </form>

          <section aria-label="답변" aria-busy={streaming} className="min-h-32 rounded-md border bg-muted/40 p-4 text-sm">
            {status === 'idle' ? (
              <p className="text-muted-foreground">질문을 입력하고 전송하면 답변이 여기에 표시됩니다.</p>
            ) : (
              <p className="leading-relaxed whitespace-pre-wrap">
                {text}
                {streaming && (
                  <span aria-hidden className="ml-0.5 inline-block h-4 w-1.5 animate-pulse bg-foreground align-text-bottom" />
                )}
              </p>
            )}
            {status === 'stopped' && <p className="mt-3 text-xs text-muted-foreground">답변 생성을 중지했습니다.</p>}
            {error && error.fieldErrors.length === 0 && (
              <p role="alert" className="mt-3 text-sm text-destructive">
                {error.displayMessage}
              </p>
            )}
          </section>
        </CardContent>
      </Card>
    </div>
  )
}
```

- [ ] **Step 4: 통과 확인**

Run: `cd frontend && npx vitest run src/features/assistant`
Expected: PASS (6 tests)

- [ ] **Step 5: 라우트·메뉴 연결**

`router.tsx` — lazy import 목록에 추가:
```tsx
const AssistantPage = lazy(() => import('@/features/assistant/AssistantPage'))
```
children 의 `notices` 라우트 아래에 추가:
```tsx
          { path: 'assistant', element: page(<AssistantPage />) },
```

`AppLayout.tsx` — import 를 `import { Bot, LayoutDashboard, LogOut, Megaphone, Rows3 } from 'lucide-react'` 로 바꾸고 `MENUS` 의 `공지사항` 아래에 추가:
```tsx
  { to: '/assistant', label: 'AI 어시스턴트 (샘플)', icon: Bot },
```

- [ ] **Step 6: 프론트 전체 검증**

Run: `cd frontend && npm run typecheck && npm run lint && npm test && npm run build`
Expected: 모두 성공 (기존 71개 + 신규 25개 테스트 통과)

- [ ] **Step 7: Commit**

```bash
git add frontend/src/features/assistant frontend/src/app/router.tsx frontend/src/layouts/AppLayout.tsx
git commit -m "Add sample AI assistant page with streaming answers

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 7: 문서 + 전체 검증 + 실제 스택 수동 확인

**Files:**
- Modify: `docs/CONVENTIONS.md` (§1 API 표 + 새 소절, §9 프론트엔드, 프론트엔드 테스트)
- Modify: `CLAUDE.md` (Backend 규칙, Frontend 규칙)

**Interfaces:**
- Consumes: Task 1~6 결과물의 이름 (`SseStream.stream`, `StreamCancelledException`, `AssistantTextGenerator`, `streamSse`, `useSseStream`, `@/test/sse`)
- Produces: 없음

- [ ] **Step 1: `docs/CONVENTIONS.md` §1 API 표의 `응답 예외` 줄을 교체**

```markdown
| 응답 예외 | 파일/엑셀 다운로드: `ResponseEntity<Resource>` 또는 `void` + `HttpServletResponse`. 스트림(SSE): `SseEmitter` (아래 "스트림 응답") |
```

- [ ] **Step 2: §1 표 바로 아래(§2 앞)에 소절 추가**

````markdown
### 스트림 응답 (SSE) — AI 답변처럼 생성되는 대로 보낼 때

```java
import static com.project.template.common.api.SseStream.stream;

@PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
public SseEmitter chat(@Valid @RequestBody ChatRequest request) {
    return stream(out -> assistantService.answer(request.prompt(), out::delta));
}
```

| 항목 | 규칙 |
|---|---|
| 이벤트 | `delta {"text"}` 여러 개 → `done {"traceId"}` 또는 `error {"code","message","traceId"}` **정확히 하나**. 연결 유지용 `:ping` 주석 |
| 시작 전 에러 | `@Valid`/권한 에러는 일반 `ApiResponse` JSON + HTTP 상태 (스트림 아님) |
| 중간 에러 | `BusinessException` → 그 코드의 `error` 이벤트. 그 외 예외 → `C999` (내부 메시지 미노출). 타임아웃 → `C408` |
| 중지 | 사용자 중지/연결 끊김 → `out.delta()` 가 `StreamCancelledException` → 잡지 말고 그대로 던져 생성(AI 호출) 중단 |
| 스레드 | 작업은 가상 스레드에서 실행, traceId·로그인 사용자 전달됨. 작업 안에서 긴 DB 트랜잭션 금지 (커넥션 점유) |
| 설정 | `STREAM_TIMEOUT`(5m), `STREAM_HEARTBEAT`(15s). nginx 는 `proxy_buffering off`, 응답에 `X-Accel-Buffering: no` |
| AI 연동 | `sample/assistant` 의 `AssistantTextGenerator` 구현체를 추가(`@Primary`)하거나 `FakeAssistantTextGenerator` 삭제 |
| 프론트 | `useSseStream()` (내부 `streamSse()`, fetch). 요청 `Accept: text/event-stream, application/json` |
| 확인 | `curl -N -X POST localhost:3000/api/assistant/chat -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -H 'Accept: text/event-stream, application/json' -d '{"prompt":"안녕"}'` |
````

- [ ] **Step 3: §9 프론트엔드 목록 두 번째 줄 아래에 추가**

```markdown
- 스트림 응답(SSE)은 `useSseStream()`(`shared/hooks`) 사용: `{ text, status, error, start, stop }`. 캐시할 서버 상태가 아니므로 TanStack Query 예외. 언마운트 시 자동 중지
```

- [ ] **Step 4: "프론트엔드 테스트" 목록의 응답 헬퍼 줄 아래에 추가**

```markdown
  - 스트림 응답: `@/test/sse` 의 `sseResponse([sseEvent('delta', { text }), sseEvent('done', {})])`, 진행 중 화면은 `controlledSse()` 로 조각을 직접 push
```

- [ ] **Step 5: `CLAUDE.md`**

Backend 규칙의 `예외는 ...` 줄 아래에 추가:
```markdown
- 스트림 응답(SSE): `import static com.project.template.common.api.SseStream.stream;` → `return stream(out -> ... out.delta(text));` (`produces = TEXT_EVENT_STREAM_VALUE`, 반환 `SseEmitter`). `StreamCancelledException` 은 잡지 않는다. 스트림 작업 안에서 긴 트랜잭션 금지
```
Frontend 규칙의 `서버 상태는 TanStack Query ...` 줄 아래에 추가:
```markdown
- 스트림 응답은 `useSseStream`(내부 `streamSse`, fetch) 사용 — TanStack Query 예외. 테스트는 `@/test/sse` 헬퍼
```

- [ ] **Step 6: 전체 검증**

Run: `cd backend && ./gradlew build`
Expected: BUILD SUCCESSFUL
Run: `cd frontend && npm run typecheck && npm run lint && npm test && npm run build`
Expected: 모두 성공

- [ ] **Step 7: 실제 스택에서 버퍼링 없는지 수동 확인 (nginx 경유)**

```bash
docker compose --profile app up -d --build
TOKEN=$(curl -s -X POST localhost:3000/api/auth/login -H 'Content-Type: application/json' \
  -d '{"loginId":"admin","password":"Admin1234!"}' | jq -r .data.accessToken)
curl -N -s -X POST localhost:3000/api/assistant/chat \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -H 'Accept: text/event-stream, application/json' -d '{"prompt":"안녕"}' \
  | perl -MTime::HiRes=time -ne 'BEGIN{$t0=time} printf "%5.2fs %s", time-$t0, $_'
```
Expected: `delta` 줄의 시간이 0.0x초부터 50ms 간격으로 늘어나고(한 번에 몰려 나오지 않음), 마지막이 `event:done` + `data:{"traceId":...}`.
브라우저에서 http://localhost:3000/assistant 로 질문 → 글자가 점진적으로 표시, 중지 버튼 동작 확인.
결과(첫 조각 시간 / 전체 시간)를 사용자에게 보고한다. 확인 후 `docker compose --profile app down` 여부는 사용자에게 묻는다 (postgres 는 원래 실행 중이었음).

- [ ] **Step 8: Commit**

```bash
git add docs/CONVENTIONS.md CLAUDE.md
git commit -m "Document SSE streaming response conventions

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```
