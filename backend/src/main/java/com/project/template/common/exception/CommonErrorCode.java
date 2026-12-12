package com.project.template.common.exception;

import org.springframework.http.HttpStatus;

public enum CommonErrorCode implements ErrorCode {

    // 400
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "C001", "입력값이 올바르지 않습니다."),
    INVALID_TYPE(HttpStatus.BAD_REQUEST, "C002", "요청 값의 형식이 올바르지 않습니다."),
    MISSING_PARAMETER(HttpStatus.BAD_REQUEST, "C003", "필수 요청 값이 누락되었습니다."),
    UNREADABLE_BODY(HttpStatus.BAD_REQUEST, "C004", "요청 본문을 읽을 수 없습니다."),

    // 401 / 403
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "A001", "인증이 필요합니다."),
    TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "A002", "인증이 만료되었습니다."),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "A003", "아이디 또는 비밀번호가 올바르지 않습니다. 여러 번 틀리면 잠시 로그인할 수 없습니다."),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "A004", "다시 로그인해 주세요."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "A100", "접근 권한이 없습니다."),
    DISABLED_USER(HttpStatus.FORBIDDEN, "A101", "사용이 중지된 계정입니다."),
    LOGIN_LOCKED(HttpStatus.TOO_MANY_REQUESTS, "A102", "로그인 시도 횟수를 초과했습니다. 잠시 후 다시 시도해 주세요."),
    PASSWORD_CHANGE_REQUIRED(HttpStatus.FORBIDDEN, "A103", "비밀번호를 변경해야 합니다."),
    INVALID_CURRENT_PASSWORD(HttpStatus.BAD_REQUEST, "A104", "현재 비밀번호가 올바르지 않습니다."),

    // 404 / 405 / 409 / 413
    NOT_FOUND(HttpStatus.NOT_FOUND, "C404", "요청한 리소스를 찾을 수 없습니다."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "C405", "지원하지 않는 요청 방식입니다."),
    CONFLICT(HttpStatus.CONFLICT, "C409", "이미 처리되었거나 충돌이 발생했습니다."),
    STREAM_TIMEOUT(HttpStatus.REQUEST_TIMEOUT, "C408", "응답 시간이 초과되었습니다."),
    PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "C413", "업로드 가능한 크기를 초과했습니다."),

    // File
    FILE_EMPTY(HttpStatus.BAD_REQUEST, "F001", "빈 파일은 업로드할 수 없습니다."),
    FILE_EXTENSION_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "F002", "허용되지 않는 파일 형식입니다."),
    FILE_IO_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "F500", "파일 처리 중 오류가 발생했습니다."),

    // External
    EXTERNAL_API_ERROR(HttpStatus.BAD_GATEWAY, "E502", "외부 시스템 연동 중 오류가 발생했습니다."),

    // 500
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "C999", "일시적인 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.");

    private final HttpStatus status;
    private final String code;
    private final String message;

    CommonErrorCode(HttpStatus status, String code, String message) {
        this.status = status;
        this.code = code;
        this.message = message;
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String message() {
        return message;
    }
}
