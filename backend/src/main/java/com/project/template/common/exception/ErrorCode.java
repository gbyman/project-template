package com.project.template.common.exception;

import org.springframework.http.HttpStatus;

/**
 * 에러 코드 계약. 도메인별 enum(예: OrderErrorCode)이 이 인터페이스를 구현한다.
 * code 는 프론트에서 분기/다국어 키로 쓰이므로 한 번 정하면 바꾸지 않는다.
 */
public interface ErrorCode {

    HttpStatus status();

    String code();

    String message();
}
