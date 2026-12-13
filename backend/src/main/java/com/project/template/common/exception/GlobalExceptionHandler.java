package com.project.template.common.exception;

import java.util.List;

import com.project.template.common.api.ApiResponse.FieldErrorDetail;
import com.project.template.common.api.ApiResponse;
import com.project.template.common.audit.AuditContext;
import com.project.template.common.audit.AuditEvents;
import com.project.template.common.audit.AuditLogWriter;
import com.project.template.common.util.ControlChars;
import com.project.template.security.SecurityMetrics;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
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

    private final AuditLogWriter auditLogWriter;
    private final SecurityMetrics securityMetrics;

    public GlobalExceptionHandler(AuditLogWriter auditLogWriter, ObjectProvider<SecurityMetrics> securityMetricsProvider) {
        this.auditLogWriter = auditLogWriter;
        this.securityMetrics = securityMetricsProvider.getIfAvailable(SecurityMetrics::noop);
    }

    /** 응답한 ErrorCode 를 남기는 요청 속성 - 감사 기록(@AuditLog)이 실패 행의 에러 코드로 읽는다 */
    public static final String ERROR_CODE_ATTRIBUTE = GlobalExceptionHandler.class.getName() + ".errorCode";

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException e) {
        e.log(log, "[BusinessException]");
        return respond(e.getErrorCode(), e.getMessage(), e.getFieldErrors().isEmpty() ? null : e.getFieldErrors());
    }

    /** @RequestBody @Valid 검증 실패 + @ModelAttribute 바인딩 실패 */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiResponse<Void>> handleBind(BindException e) {
        List<FieldErrorDetail> errors = e.getBindingResult().getFieldErrors().stream()
                // 바인딩 실패(타입 불일치)의 기본 메시지에는 입력값이 들어 있다 → 고정 문구
                .map(fe -> fieldError(fe.getField(),
                        fe.isBindingFailure() ? CommonErrorCode.INVALID_TYPE.message() : fe.getDefaultMessage()))
                .toList();
        return validationFailed(errors);
    }

    /** 메서드 파라미터(@RequestParam @Min 등) 검증 실패 (Spring 6.1+) */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodValidation(HandlerMethodValidationException e) {
        List<FieldErrorDetail> errors = e.getParameterValidationResults().stream()
                .flatMap(r -> r.getResolvableErrors().stream()
                        .map(err -> fieldError(r.getMethodParameter().getParameterName(), err.getDefaultMessage())))
                .toList();
        return validationFailed(errors);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraint(ConstraintViolationException e) {
        List<FieldErrorDetail> errors = e.getConstraintViolations().stream()
                .map(v -> fieldError(v.getPropertyPath().toString(), v.getMessage()))
                .toList();
        return validationFailed(errors);
    }

    /**
     * 거부된 입력값은 응답·로그에 남기지 않는다 - 아이디 칸에 잘못 친 비밀번호, 형식이 틀린 개인정보 등
     * 필드 이름만으로는 비밀값인지 알 수 없다. rejectedValue 는 API 계약 호환용으로 남겨 두고 항상 null.
     */
    private static FieldErrorDetail fieldError(String field, String reason) {
        return new FieldErrorDetail(field, null, reason);
    }

    private static ResponseEntity<ApiResponse<Void>> validationFailed(List<FieldErrorDetail> errors) {
        log.warn("[Validation] {}", errors.stream().map(e -> e.field() + ": " + e.reason()).toList());
        return respond(CommonErrorCode.INVALID_INPUT, errors);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        log.warn("[TypeMismatch] param={} value={}", e.getName(), ControlChars.strip(e.getValue()));   // 로그 위조 방지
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
        // 메시지에는 입력값이 그대로 들어간다(개인정보·비밀번호일 수 있음) - 종류만 남긴다
        log.warn("[NotReadable] {}", e.getMostSpecificCause().getClass().getSimpleName());
        return respond(CommonErrorCode.UNREADABLE_BODY);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.warn("[MethodNotAllowed] {}", e.getMethod());
        return respond(CommonErrorCode.METHOD_NOT_ALLOWED);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoResource(NoResourceFoundException e) {
        log.warn("[NotFound] {}", ControlChars.strip(e.getResourcePath()));
        return respond(CommonErrorCode.NOT_FOUND);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleMaxUpload(MaxUploadSizeExceededException e) {
        log.warn("[UploadTooLarge] {}", e.getMessage());
        return respond(CommonErrorCode.PAYLOAD_TOO_LARGE);
    }

    /** JPA @Version 낙관적 락 충돌 - 동시 수정 시 500 대신 409 CONFLICT */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ApiResponse<Void>> handleOptimisticLock(ObjectOptimisticLockingFailureException e) {
        log.warn("[OptimisticLock] entity={} id={}", e.getPersistentClassName(), e.getIdentifier());
        return respond(CommonErrorCode.CONFLICT, "다른 사용자가 먼저 수정했습니다. 새로고침 후 다시 시도해 주세요.", null);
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
                : respond(CommonErrorCode.STREAM_TIMEOUT);
    }

    // ---------- Security ----------

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> handleAuthentication(AuthenticationException e) {
        CommonErrorCode code = isExpired(e) ? CommonErrorCode.TOKEN_EXPIRED
                : (e instanceof DisabledException ? CommonErrorCode.DISABLED_USER : CommonErrorCode.UNAUTHORIZED);
        log.warn("[Authentication] code={} message={}", code.code(), e.getMessage());
        return respond(code);
    }

    /**
     * URL 권한(RestAccessDeniedHandler 가 위임)과 메서드 권한(@PreAuthorize) 거부가 모두 여기로 온다 → ACCESS_DENIED 감사 기록.
     * {@code @AuditLog} API 의 거부는 그 API 의 FAILURE 기록에 남으므로 따로 남기지 않는다.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(AccessDeniedException e, HttpServletRequest request) {
        log.warn("[AccessDenied] {}", e.getMessage());
        securityMetrics.recordAccessDenied();
        if (!AuditContext.isAudited(request)) {
            auditLogWriter.write(AuditEvents.accessDenied(request));
        }
        return respond(CommonErrorCode.FORBIDDEN);
    }

    // ---------- Fallback ----------

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception e) {
        // 위에서 개별 처리하지 않은 Spring MVC 표준 예외(415 Unsupported Media Type, 406 등)는 원래 4xx 상태 유지
        if (e instanceof ErrorResponse er && er.getStatusCode().is4xxClientError()) {
            log.warn("[ClientError] status={} {}", er.getStatusCode().value(), e.getMessage());
            return respond(er.getStatusCode(), CommonErrorCode.INVALID_INPUT, CommonErrorCode.INVALID_INPUT.message(), null);
        }
        log.error("[UnexpectedException] {}", e.getMessage(), e);
        return respond(CommonErrorCode.INTERNAL_ERROR);
    }

    private static ResponseEntity<ApiResponse<Void>> respond(ErrorCode code) {
        return respond(code, code.message(), null);
    }

    private static ResponseEntity<ApiResponse<Void>> respond(ErrorCode code, List<FieldErrorDetail> errors) {
        return respond(code, code.message(), errors);
    }

    private static ResponseEntity<ApiResponse<Void>> respond(ErrorCode code, String message,
                                                             List<FieldErrorDetail> errors) {
        return respond(code.status(), code, message, errors);
    }

    /** status 를 ErrorCode 와 다르게 줄 때 (표준 4xx 예외는 원래 상태 유지) */
    private static ResponseEntity<ApiResponse<Void>> respond(HttpStatusCode status, ErrorCode code, String message,
                                                             List<FieldErrorDetail> errors) {
        rememberForAudit(code);
        return ResponseEntity.status(status).body(ApiResponse.fail(code, message, errors));
    }

    /** 감사 기록(@AuditLog)이 실패 행에 에러 코드를 남기도록 요청 속성에 둔다 */
    private static void rememberForAudit(ErrorCode code) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.setAttribute(ERROR_CODE_ATTRIBUTE, code.code(), RequestAttributes.SCOPE_REQUEST);
        }
    }

    /** Spring Security JWT 검증 실패 메시지에 "expired" 가 포함되면 만료로 판단 (프론트 refresh 분기용) */
    private static boolean isExpired(AuthenticationException e) {
        String msg = e.getMessage();
        return msg != null && msg.toLowerCase().contains("expired");
    }
}
