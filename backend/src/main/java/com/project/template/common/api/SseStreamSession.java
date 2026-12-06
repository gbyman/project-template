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

    void fail(ErrorCode code) {
        fail(code, code.message());
    }

    void fail(ErrorCode code, String message) {
        terminate("error", new ErrorEvent(code.code(), message, traceId));
    }

    void timeout() {
        fail(CommonErrorCode.STREAM_TIMEOUT);
    }

    /** 더 보내지 않는다 (클라이언트 연결 끊김 / 컨테이너 완료 콜백) */
    void markClosed() {
        closed.countDown();
    }

    boolean isClosed() {
        return closed.getCount() == 0;
    }

    /** heartbeat 대기. 닫히면 즉시 true, 시간이 지나면 false (나노초 단위: 1ms 미만 대기도 0 으로 잘리지 않게) */
    boolean awaitClosed(Duration timeout) throws InterruptedException {
        return closed.await(timeout.toNanos(), TimeUnit.NANOSECONDS);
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
