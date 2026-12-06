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
