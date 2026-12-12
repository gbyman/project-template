package com.project.template.common.api;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.project.template.common.exception.ErrorCode;
import com.project.template.common.logging.MdcUtils;
import com.project.template.common.util.DateTimeUtils;

/**
 * 모든 REST 응답의 공통 포맷.
 *
 * <pre>
 * 성공: { "success": true,  "data": {...}, "traceId": "...", "timestamp": "..." }
 * 실패: { "success": false, "error": { "code": "C001", "message": "...", "fieldErrors": [...] }, "traceId": "..." }
 * </pre>
 * traceId 는 로그 검색 키이므로 프론트 에러 화면에 노출해 고객이 문의할 때 전달받도록 한다.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(
        boolean success,
        T data,
        ErrorBody error,
        String traceId,
        LocalDateTime timestamp) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null, MdcUtils.currentTraceId(), DateTimeUtils.now());
    }

    public static ApiResponse<Void> ok() {
        return ok(null);
    }

    public static ApiResponse<Void> fail(ErrorCode errorCode) {
        return fail(errorCode, errorCode.message(), null);
    }

    public static ApiResponse<Void> fail(ErrorCode errorCode, String message, List<FieldErrorDetail> fieldErrors) {
        return new ApiResponse<>(false, null,
                new ErrorBody(errorCode.code(), message, fieldErrors),
                MdcUtils.currentTraceId(), DateTimeUtils.now());
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ErrorBody(String code, String message, List<FieldErrorDetail> fieldErrors) {
    }

    /** rejectedValue 는 항상 null (입력값을 되돌려주지 않는다 - GlobalExceptionHandler). API 계약 호환용으로만 남아 있다 */
    public record FieldErrorDetail(String field, Object rejectedValue, String reason) {
    }
}
