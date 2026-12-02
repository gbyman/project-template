package com.fde.template.common.exception;

/**
 * 예상 가능한 비즈니스 예외. GlobalExceptionHandler 가 ErrorCode 의 status/code 로 응답한다.
 * <pre>
 * throw new BusinessException(NoticeErrorCode.NOTICE_NOT_FOUND);
 * throw new BusinessException(CommonErrorCode.INVALID_INPUT, "종료일은 시작일 이후여야 합니다.");
 * </pre>
 */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.message());
        this.errorCode = errorCode;
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public BusinessException(ErrorCode errorCode, Throwable cause) {
        super(errorCode.message(), cause);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
