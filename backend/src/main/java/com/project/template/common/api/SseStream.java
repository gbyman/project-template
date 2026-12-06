package com.project.template.common.api;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.exception.ErrorCode;
import com.project.template.common.logging.MdcKeys;
import com.project.template.common.logging.MdcUtils;
import com.project.template.config.properties.AppProperties;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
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
 *   <li>작업은 스트림 전용 가상 스레드에서 실행 (공용 executor 동시 실행 제한과 무관). traceId/userId(MDC)와 로그인 사용자(SecurityContext) 전달</li>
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

    /** 컨테이너 타임아웃은 app.stream.timeout(+heartbeat) 보다 이만큼 늦게 → watch() 의 C408 이 먼저 나간다 */
    private static final Duration CONTAINER_TIMEOUT_MARGIN = Duration.ofSeconds(30);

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
        // 타임아웃(C408)은 watch() 가 보낸다. 컨테이너 타임아웃은 그보다 늦게 두는 안전장치일 뿐:
        // Spring 7.1 SseEmitter 는 onTimeout 콜백 전에 이미 완료 처리되어 그 안에서 이벤트를 보낼 수 없다.
        SseEmitter emitter = new SseEmitter(s.timeout().plus(s.heartbeat()).plus(CONTAINER_TIMEOUT_MARGIN).toMillis());
        SseStreamSession session = new SseStreamSession(new EmitterSink(emitter), MDC.get(MdcKeys.TRACE_ID));
        // 컨테이너 콜백은 요청 필터 밖(컨테이너 스레드)에서 돈다 → 요청의 traceId/userId 를 다시 넣고 로그
        Map<String, String> requestMdc = MDC.getCopyOfContextMap();
        emitter.onTimeout(() -> MdcUtils.runWith(requestMdc, () -> {
            log.warn("[Stream] container timeout (backstop)");
            session.markClosed();
        }));
        emitter.onError(e -> session.markClosed());
        emitter.onCompletion(session::markClosed);
        disableBuffering();

        // executor 의 MdcTaskDecorator 가 MDC 를, DelegatingSecurityContextRunnable 이 로그인 사용자를 넘긴다
        s.executor().execute(new DelegatingSecurityContextRunnable(() -> run(task, session),
                SecurityContextHolder.getContext()));
        s.executor().execute(() -> watch(session, s.heartbeat(), s.timeout()));
        return emitter;
    }

    private static void run(StreamTask task, SseStreamSession session) {
        try {
            task.run(session);
            session.finish();
        } catch (StreamCancelledException e) {
            log.info("[Stream] stopped: {}", e.getMessage());
        } catch (AccessDeniedException e) {
            // 작업 안의 권한 검사(@PreAuthorize 등) 실패 - 일반 요청의 403 과 같은 코드, 4xx 이므로 WARN
            log.warn("[Stream] access denied: {}", e.getMessage());
            session.fail(CommonErrorCode.FORBIDDEN, CommonErrorCode.FORBIDDEN.message());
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

    /**
     * 스트림 감시: heartbeat 마다 ": ping", timeout 이 지나면 C408 error 이벤트로 끝낸다.
     * 스트림이 닫히면(done/error/연결 끊김) 즉시 빠져나온다.
     */
    static void watch(SseStreamSession session, Duration heartbeat, Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        try {
            while (true) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    log.warn("[Stream] timeout after {}", timeout);
                    session.timeout();
                    return;
                }
                if (session.awaitClosed(Duration.ofNanos(Math.min(heartbeat.toNanos(), remaining)))) {
                    return;
                }
                if (deadline - System.nanoTime() > 0) {
                    session.ping();
                }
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
