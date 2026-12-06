package com.project.template.common.exception;

import java.util.List;

import com.project.template.common.api.ApiResponse.FieldErrorDetail;
import org.slf4j.Logger;

/**
 * 예상 가능한 비즈니스 예외. GlobalExceptionHandler 가 ErrorCode 의 status/code 로 응답한다.
 * <pre>
 * throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
 * throw new BusinessException(CommonErrorCode.INVALID_INPUT, "종료일은 시작일 이후여야 합니다.");
 * </pre>
 */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;
    private final List<FieldErrorDetail> fieldErrors;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.message());
        this.errorCode = errorCode;
        this.fieldErrors = List.of();
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
        this.fieldErrors = List.of();
    }

    public BusinessException(ErrorCode errorCode, Throwable cause) {
        super(errorCode.message(), cause);
        this.errorCode = errorCode;
        this.fieldErrors = List.of();
    }

    /**
     * 특정 입력 필드의 오류 - 응답 fieldErrors 로 내려가 프론트 폼이 해당 칸에 표시한다.
     * <pre>throw new BusinessException(CommonErrorCode.INVALID_INPUT, "password", "비밀번호는 아이디와 같을 수 없습니다.");</pre>
     */
    public BusinessException(ErrorCode errorCode, String field, String reason) {
        super(errorCode.message());
        this.errorCode = errorCode;
        this.fieldErrors = List.of(new FieldErrorDetail(field, null, reason));
    }

    public List<FieldErrorDetail> getFieldErrors() {
        return fieldErrors;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    /** 로그 정책: 4xx → WARN (스택 없음), 5xx → ERROR (스택 포함). REST(GlobalExceptionHandler)·SSE(SseStream) 공통 */
    public void log(Logger logger, String label) {
        if (errorCode.status().is5xxServerError()) {
            logger.error("{} code={} message={}", label, errorCode.code(), getMessage(), this);
        } else {
            logger.warn("{} code={} message={}", label, errorCode.code(), getMessage());
        }
    }
}
