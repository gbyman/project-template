package com.fde.template.common.api;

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
