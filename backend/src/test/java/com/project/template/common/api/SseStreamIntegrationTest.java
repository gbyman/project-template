package com.project.template.common.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.logging.MdcKeys;
import com.project.template.support.TestStreamScript;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockAsyncContext;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 스트림 응답(SseStream) 통합 테스트 - 실제 필터 체인(traceId, Security, async dispatch) + SseStream.
 * 테스트 전용 엔드포인트(POST /api/test/stream)가 TestStreamScript 에 테스트가 정한 동작을 실행한다.
 */
@ExtendWith(OutputCaptureExtension.class)
class SseStreamIntegrationTest extends ApiIntegrationTestBase {

    record Event(String name, String data) {
    }

    @Autowired
    TestStreamScript script;

    private User user;

    @BeforeEach
    void setUp() {
        user = createUser(UserRole.USER);
        script.reset();
    }

    private MockHttpServletRequestBuilder chat(String json, String traceId) {
        return post("/api/test/stream")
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
        script.behavior = (prompt, out) -> {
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

    /** 스트림은 공용 @Async executor 가 아닌 전용 virtual thread(vt-sse-)에서 비동기로 실행된다 */
    @Test
    void runsOnDedicatedSseVirtualThreadExecutorWithoutBlockingRequest() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean finished = new AtomicBoolean();
        AtomicReference<String> threadName = new AtomicReference<>();
        AtomicBoolean isVirtual = new AtomicBoolean();
        script.behavior = (prompt, out) -> {
            threadName.set(Thread.currentThread().getName());
            isVirtual.set(Thread.currentThread().isVirtual());
            try {
                release.await(3, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            out.accept("끝");
            finished.set(true);
        };

        MvcResult started = mvc.perform(chat("{\"prompt\":\"q\"}", "trace-sse-exec1"))
                .andExpect(request().asyncStarted())
                .andReturn();

        assertThat(finished).as("요청 스레드는 스트림 작업이 끝나기를 기다리지 않고 바로 반환해야 한다").isFalse();
        release.countDown();
        MvcResult done = mvc.perform(asyncDispatch(started)).andExpect(status().isOk()).andReturn();
        assertThat(done.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("event:delta").contains("event:done");
        assertThat(isVirtual).isTrue();
        assertThat(threadName.get()).startsWith("vt-sse-");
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
    void scriptSeesTraceIdAndLoggedInUser() throws Exception {
        stream("{\"prompt\":\"q\"}", "trace-ctx-00001");

        assertThat(script.seenTraceId).isEqualTo("trace-ctx-00001");
        assertThat(script.seenLoginId).isEqualTo(user.getLoginId());
    }

    @Test
    void businessErrorMidStream_endsWithErrorEventOfThatCode() throws Exception {
        script.behavior = (prompt, out) -> {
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
        script.behavior = (prompt, out) -> {
            throw new IllegalStateException("db password=secret123");
        };

        MvcResult result = stream("{\"prompt\":\"q\"}", "trace-unexpected1");

        List<Event> events = events(result);
        assertThat(events).extracting(Event::name).containsExactly("error");
        assertThat(JsonPath.<String>read(events.get(0).data(), "$.code")).isEqualTo("C999");
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain("secret123");
    }

    /** 생성기가 스스로 StreamCancelledException 을 던져도(연결은 살아 있음) 스트림은 error 이벤트로 끝나야 한다 */
    @Test
    @Timeout(30)
    void generatorThrowingStreamCancelledItself_stillEndsWithAnErrorEvent() throws Exception {
        script.behavior = (prompt, out) -> {
            out.accept("부분");
            throw new StreamCancelledException("interrupted");
        };

        List<Event> events = events(stream("{\"prompt\":\"q\"}", "trace-selfcancel1"));

        assertThat(events).extracting(Event::name).containsExactly("delta", "error");
        assertThat(JsonPath.<String>read(events.get(1).data(), "$.code")).isEqualTo("C999");
    }

    /** 스트림 작업 안의 권한 오류(@PreAuthorize 등)는 C999/ERROR 가 아니라 A100 error 이벤트 + WARN */
    @Test
    void accessDeniedInsideStream_isForbiddenErrorEvent(CapturedOutput output) throws Exception {
        script.behavior = (prompt, out) -> {
            throw new AccessDeniedException("Access Denied");
        };

        List<Event> events = events(stream("{\"prompt\":\"q\"}", "trace-denied-0001"));

        assertThat(events).extracting(Event::name).containsExactly("error");
        String error = events.get(0).data();
        assertThat(JsonPath.<String>read(error, "$.code")).isEqualTo(CommonErrorCode.FORBIDDEN.code());
        assertThat(JsonPath.<String>read(error, "$.message")).isEqualTo(CommonErrorCode.FORBIDDEN.message());
        assertThat(JsonPath.<String>read(error, "$.traceId")).isEqualTo("trace-denied-0001");
        assertThat(output.getAll()).doesNotContain("[Stream] unexpected error");
    }

    @Test
    void validationError_returns400ApiResponseWithoutStreaming() throws Exception {
        mvc.perform(chat("{\"prompt\":\"   \"}", "trace-blank-0001"))
                .andExpect(status().isBadRequest())
                .andExpect(request().asyncNotStarted())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("C001"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("prompt"));
        assertThat(script.called).isFalse();
    }

    @Test
    void withoutToken_returns401ApiResponse() throws Exception {
        mvc.perform(post("/api/test/stream")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
                        .content("{\"prompt\":\"q\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("A001"));
        assertThat(script.called).isFalse();
    }

    /**
     * 첫 조각을 보낸 뒤 멈춰 있는 스트림 작업로 스트림을 시작하고, 컨테이너 이벤트(연결 끊김/타임아웃)를 일으킨 뒤
     * 스트림 작업가 다음 조각에서 멈추는지 확인한다. 반환값: 스트림 작업가 StreamCancelledException 으로 멈췄는지
     */
    private boolean streamThenContainerEvent(String traceId, ContainerEvent event) throws Exception {
        CountDownLatch firstSent = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        AtomicBoolean cancelled = new AtomicBoolean();
        script.behavior = (prompt, out) -> {
            try {
                out.accept("부분");
                firstSent.countDown();
                resume.await(5, TimeUnit.SECONDS);
                out.accept("다음");
            } catch (StreamCancelledException e) {
                cancelled.set(true);
                throw e;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                finished.countDown();
            }
        };
        MvcResult started = mvc.perform(chat("{\"prompt\":\"q\"}", traceId))
                .andExpect(request().asyncStarted()).andReturn();
        assertThat(firstSent.await(5, TimeUnit.SECONDS)).isTrue();

        MockAsyncContext ctx = (MockAsyncContext) started.getRequest().getAsyncContext();
        for (AsyncListener listener : List.copyOf(ctx.getListeners())) {
            event.fire(listener, ctx);
        }
        resume.countDown();
        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
        mvc.perform(asyncDispatch(started));
        return cancelled.get();
    }

    @FunctionalInterface
    interface ContainerEvent {
        void fire(AsyncListener listener, MockAsyncContext ctx) throws IOException;
    }

    @Test
    void clientDisconnect_stopsGenerationWithoutErrorLog(CapturedOutput output) throws Exception {
        boolean cancelled = streamThenContainerEvent("trace-disconnect1",
                (listener, ctx) -> listener.onError(new AsyncEvent(ctx, new IOException("Broken pipe"))));

        assertThat(cancelled).as("연결이 끊기면 스트림 작업는 다음 조각에서 멈춘다").isTrue();
        assertThat(output.getAll()).doesNotContain("[UnexpectedException]");
    }

    @Test
    void containerTimeoutAfterStreamStarted_stopsGenerationWithoutErrorLog(CapturedOutput output) throws Exception {
        boolean cancelled = streamThenContainerEvent("trace-ctimeout1",
                (listener, ctx) -> listener.onTimeout(new AsyncEvent(ctx)));

        assertThat(cancelled).isTrue();
        assertThat(output.getAll()).doesNotContain("[UnexpectedException]");
    }

    /** 컨테이너 콜백과 async dispatch 의 로그에도 요청의 traceId / userId 가 남아야 문의코드로 찾을 수 있다 */
    @Test
    void containerTimeoutLogs_carryTraceIdAndUserId(CapturedOutput output) throws Exception {
        streamThenContainerEvent("trace-tolog-0001", (listener, ctx) -> listener.onTimeout(new AsyncEvent(ctx)));

        String mdc = "[trace-tolog-0001] [" + user.getLoginId() + "]";
        assertThat(logLine(output, "[Stream] container timeout (backstop)")).contains(mdc);
        assertThat(logLine(output, "[AsyncTimeout]")).contains(mdc);
    }

    /** 마지막으로 marker 가 찍힌 로그 줄 (색상 코드 제거) */
    private static String logLine(CapturedOutput output, String marker) {
        return output.getAll().lines()
                .map(line -> line.replaceAll("\u001B\\[[;\\d]*m", ""))
                .filter(line -> line.contains(marker))
                .reduce((first, second) -> second)
                .orElseThrow(() -> new AssertionError("log line not found: " + marker));
    }
}
