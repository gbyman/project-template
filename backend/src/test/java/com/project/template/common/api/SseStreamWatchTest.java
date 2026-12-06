package com.project.template.common.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/**
 * 스트림 감시 루프 (heartbeat + 타임아웃).
 * 타임아웃 C408 은 컨테이너 onTimeout 콜백이 아니라 이 루프에서 보낸다:
 * Spring 7.1 의 SseEmitter 는 onTimeout 콜백 전에 이미 완료 처리되어 그 안에서는 send 할 수 없다.
 */
class SseStreamWatchTest {

    private final SseStreamSessionTest.RecordingSink sink = new SseStreamSessionTest.RecordingSink();
    private final SseStreamSession session = new SseStreamSession(sink, "trace-1");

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
