package com.project.template.common.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import com.project.template.common.exception.CommonErrorCode;
import org.junit.jupiter.api.Nested;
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

    /** 타임아웃 직전 1ms 미만 남은 대기가 0 으로 잘리면 watch() 가 쉬지 않고 돌며 ping 을 연달아 보낸다 */
    @Test
    void awaitClosed_waitsForSubMillisecondDurations() throws Exception {
        long start = System.nanoTime();
        for (int i = 0; i < 20; i++) {
            assertThat(session.awaitClosed(Duration.ofNanos(900_000))).isFalse();
        }

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofMillis(18));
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

    /**
     * 스트림 감시 루프 (heartbeat + 타임아웃).
     * 타임아웃 C408 은 컨테이너 onTimeout 콜백이 아니라 이 루프에서 보낸다.
     */
    @Nested
    class Watch {

        @Test
        void sendsPingsThenC408AtTheDeadline_andStopsTheGenerator() {
            assertTimeoutPreemptively(Duration.ofSeconds(2),
                    () -> SseStream.watch(session, Duration.ofMillis(20), Duration.ofMillis(110)));

            assertThat(sink.sent).contains(":ping");
            assertThat(sink.sent.getLast())
                    .isEqualTo("error ErrorEvent[code=C408, message=응답 시간이 초과되었습니다., traceId=trace-1]");
            assertThat(sink.completed).isTrue();
            assertThatThrownBy(() -> session.delta("늦은 조각")).isInstanceOf(StreamCancelledException.class);
        }

        @Test
        void returnsAsSoonAsTheStreamCloses_withoutTimeoutEvent() {
            session.finish();

            assertTimeoutPreemptively(Duration.ofSeconds(1),
                    () -> SseStream.watch(session, Duration.ofSeconds(10), Duration.ofMinutes(5)));

            assertThat(sink.sent).containsExactly("done Done[traceId=trace-1]");
        }
    }
}
