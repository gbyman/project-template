package com.project.template.common.exception;

import java.util.List;
import java.util.Locale;

import com.project.template.common.api.ApiResponse;
import com.project.template.common.api.ApiResponse.FieldErrorDetail;
import com.project.template.common.audit.AuditLogInterceptor;
import com.project.template.security.PasswordChangeRequiredException;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BindException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 전역 예외 처리. 모든 실패 응답을 {@link ApiResponse#fail} 형식으로 통일한다.
 * <p>
 * Spring Security 필터 단계의 401/403 도 {@code RestAuthenticationEntryPoint}/{@code RestAccessDeniedHandler}
 * 가 HandlerExceptionResolver 로 위임하므로 여기서 같은 포맷으로 처리된다.
 * <p>
 * 로그 레벨 정책: 4xx → WARN (스택 없음), 5xx → ERROR (스택 포함)
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException e) {
        ErrorCode code = e.getErrorCode();
        if (code.status().is5xxServerError()) {
            log.error("[BusinessException] code={} message={}", code.code(), e.getMessage(), e);
        } else {
            log.warn("[BusinessException] code={} message={}", code.code(), e.getMessage());
        }
        return respond(code, e.getMessage(), e.getFieldErrors().isEmpty() ? null : e.getFieldErrors());
    }

    /** @RequestBody @Valid 검증 실패 + @ModelAttribute 바인딩 실패 */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiResponse<Void>> handleBind(BindException e) {
        List<FieldErrorDetail> errors = e.getBindingResult().getFieldErrors().stream()
                .map(fe -> new FieldErrorDetail(fe.getField(), safeValue(fe.getField(), fe.getRejectedValue()),
                        fe.getDefaultMessage()))
                .toList();
        log.warn("[Validation] {}", errors);
        return respond(CommonErrorCode.INVALID_INPUT, CommonErrorCode.INVALID_INPUT.message(), errors);
    }

    /** 메서드 파라미터(@RequestParam @Min 등) 검증 실패 (Spring 6.1+) */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodValidation(HandlerMethodValidationException e) {
        List<FieldErrorDetail> errors = e.getParameterValidationResults().stream()
                .flatMap(r -> r.getResolvableErrors().stream()
                        .map(err -> new FieldErrorDetail(r.getMethodParameter().getParameterName(),
                                safeValue(r.getMethodParameter().getParameterName(), r.getArgument()),
                                err.getDefaultMessage())))
                .toList();
        log.warn("[Validation] {}", errors);
        return respond(CommonErrorCode.INVALID_INPUT, CommonErrorCode.INVALID_INPUT.message(), errors);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraint(ConstraintViolationException e) {
        List<FieldErrorDetail> errors = e.getConstraintViolations().stream()
                .map(v -> new FieldErrorDetail(v.getPropertyPath().toString(),
                        safeValue(v.getPropertyPath().toString(), v.getInvalidValue()), v.getMessage()))
                .toList();
        log.warn("[Validation] {}", errors);
        return respond(CommonErrorCode.INVALID_INPUT, CommonErrorCode.INVALID_INPUT.message(), errors);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        log.warn("[TypeMismatch] param={} value={}", e.getName(), e.getValue());
        return respond(CommonErrorCode.INVALID_TYPE,
                CommonErrorCode.INVALID_TYPE.message() + " (" + e.getName() + ")", null);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParam(MissingServletRequestParameterException e) {
        log.warn("[MissingParameter] {}", e.getParameterName());
        return respond(CommonErrorCode.MISSING_PARAMETER,
                CommonErrorCode.MISSING_PARAMETER.message() + " (" + e.getParameterName() + ")", null);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotReadable(HttpMessageNotReadableException e) {
        log.warn("[NotReadable] {}", e.getMostSpecificCause().getMessage());
        return respond(CommonErrorCode.UNREADABLE_BODY, CommonErrorCode.UNREADABLE_BODY.message(), null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.warn("[MethodNotAllowed] {}", e.getMethod());
        return respond(CommonErrorCode.METHOD_NOT_ALLOWED, CommonErrorCode.METHOD_NOT_ALLOWED.message(), null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoResource(NoResourceFoundException e) {
        log.warn("[NotFound] {}", e.getResourcePath());
        return respond(CommonErrorCode.NOT_FOUND, CommonErrorCode.NOT_FOUND.message(), null);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleMaxUpload(MaxUploadSizeExceededException e) {
        log.warn("[UploadTooLarge] {}", e.getMessage());
        return respond(CommonErrorCode.PAYLOAD_TOO_LARGE, CommonErrorCode.PAYLOAD_TOO_LARGE.message(), null);
    }

    // ---------- 비동기 응답 (SSE 스트림) ----------

    /** 스트림 중 클라이언트가 연결을 끊음 (사용자 중지 / 창 닫기) - 정상 동작이므로 응답·에러 로그 없음 */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void handleClientGone(AsyncRequestNotUsableException e) {
        log.debug("[ClientGone] {}", e.getMessage());
    }

    /**
     * 컨테이너 비동기 타임아웃. 스트림 타임아웃(C408 이벤트)은 SseStream 이 먼저 보내므로 여기는 안전장치다.
     * 이미 스트림을 보내기 시작했으면(commit) JSON 에러 본문을 쓸 수 없으므로 응답하지 않는다.
     */
    @ExceptionHandler(AsyncRequestTimeoutException.class)
    public ResponseEntity<ApiResponse<Void>> handleAsyncTimeout(AsyncRequestTimeoutException e,
                                                                HttpServletResponse response) {
        log.warn("[AsyncTimeout] committed={}", response.isCommitted());
        return response.isCommitted() ? null
                : respond(CommonErrorCode.STREAM_TIMEOUT, CommonErrorCode.STREAM_TIMEOUT.message(), null);
    }

    // ---------- Security ----------

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> handleAuthentication(AuthenticationException e) {
        CommonErrorCode code = isExpired(e) ? CommonErrorCode.TOKEN_EXPIRED
                : (e instanceof DisabledException ? CommonErrorCode.DISABLED_USER : CommonErrorCode.UNAUTHORIZED);
        log.warn("[Authentication] code={} message={}", code.code(), e.getMessage());
        return respond(code, code.message(), null);
    }

    /** pwc 토큰으로 허용 API 외 호출 (PasswordChangeRequiredFilter) */
    @ExceptionHandler(PasswordChangeRequiredException.class)
    public ResponseEntity<ApiResponse<Void>> handlePasswordChangeRequired(PasswordChangeRequiredException e) {
        log.warn("[AccessDenied] password change required");
        return respond(CommonErrorCode.PASSWORD_CHANGE_REQUIRED, CommonErrorCode.PASSWORD_CHANGE_REQUIRED.message(), null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(AccessDeniedException e) {
        log.warn("[AccessDenied] {}", e.getMessage());
        return respond(CommonErrorCode.FORBIDDEN, CommonErrorCode.FORBIDDEN.message(), null);
    }

    // ---------- Fallback ----------

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception e) {
        // 위에서 개별 처리하지 않은 Spring MVC 표준 예외(415 Unsupported Media Type, 406 등)는 원래 4xx 상태 유지
        if (e instanceof ErrorResponse er && er.getStatusCode().is4xxClientError()) {
            log.warn("[ClientError] status={} {}", er.getStatusCode().value(), e.getMessage());
            rememberForAudit(CommonErrorCode.INVALID_INPUT);
            return ResponseEntity.status(er.getStatusCode())
                    .body(ApiResponse.fail(CommonErrorCode.INVALID_INPUT, CommonErrorCode.INVALID_INPUT.message(), null));
        }
        log.error("[UnexpectedException] {}", e.getMessage(), e);
        return respond(CommonErrorCode.INTERNAL_ERROR, CommonErrorCode.INTERNAL_ERROR.message(), null);
    }

    /**
     * 비밀번호 필드의 거부된 값은 로그·응답에 남기지 않는다 (규칙 위반 값은 실제 비밀번호와 비슷한 경우가 많다).
     * 마스킹(MaskingUtils)은 "password=" 형태만 잡으므로 FieldErrorDetail 의 rejectedValue 는 여기서 지운다.
     */
    private static Object safeValue(String field, Object value) {
        return field != null && field.toLowerCase(Locale.ROOT).contains("password") ? null : value;
    }

    private static ResponseEntity<ApiResponse<Void>> respond(ErrorCode code, String message,
                                                             List<FieldErrorDetail> errors) {
        rememberForAudit(code);
        return ResponseEntity.status(code.status()).body(ApiResponse.fail(code, message, errors));
    }

    /** 감사 기록(@AuditLog)이 실패 행에 에러 코드를 남기도록 요청 속성에 둔다 */
    private static void rememberForAudit(ErrorCode code) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.setAttribute(AuditLogInterceptor.ERROR_CODE_ATTRIBUTE, code.code(), RequestAttributes.SCOPE_REQUEST);
        }
    }

    /** Spring Security JWT 검증 실패 메시지에 "expired" 가 포함되면 만료로 판단 (프론트 refresh 분기용) */
    private static boolean isExpired(AuthenticationException e) {
        String msg = e.getMessage();
        return msg != null && msg.toLowerCase().contains("expired");
    }
}
