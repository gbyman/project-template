package com.project.template.common.audit;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;

import com.project.template.common.api.PageQuery;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.GlobalExceptionHandler;
import com.project.template.common.masking.MaskingUtils;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.util.StringUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * {@link AuditLog} 가 붙은 API 를 기록한다 (/api/**).
 * <ul>
 *   <li>preHandle: 사유 필수면 X-Access-Reason 검사 - 없으면 FAILURE 를 여기서 기록하고 400 (핸들러·파일 생성 전)</li>
 *   <li>afterCompletion: 컨트롤러는 트랜잭션 밖이므로 업무 트랜잭션은 이미 커밋/롤백됐다 → 응답 상태로 결과를 정한다.
 *       GlobalExceptionHandler 가 처리한 예외는 ex 가 null 이고 상태만 4xx/5xx 이므로 상태로 판정하고,
 *       에러 코드는 {@link GlobalExceptionHandler#ERROR_CODE_ATTRIBUTE} 요청 속성에서 읽는다</li>
 * </ul>
 */
public class AuditLogInterceptor implements HandlerInterceptor {

    /** 목록 한 페이지 최대 크기와 같다 - 화면에 보인 정보주체가 모두 접속기록에 남아야 한다 */
    static final int MAX_TARGETS = PageQuery.MAX_SIZE;

    private final AuditLogWriter writer;

    public AuditLogInterceptor(AuditLogWriter writer) {
        this.writer = writer;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        AuditLog audit = annotation(handler);
        // 비동기 응답(Callable·SSE)은 끝날 때 인터셉터가 다시 불린다 - 처음 요청에서 만든 컨텍스트(대상·사유)를 그대로 쓴다
        if (audit == null || request.getDispatcherType() == DispatcherType.ASYNC) {
            return true;
        }
        AuditContext ctx = AuditContext.begin(request);
        if (audit.requireReason()) {
            try {
                ctx.reason(AccessReason.require(request.getHeader(AccessReason.HEADER)));
            } catch (BusinessException e) {
                // 예외를 던진 인터셉터에는 afterCompletion 이 오지 않으므로 거부 기록은 여기서 남긴다
                record(request, audit, ctx, AuditResult.FAILURE, e.getErrorCode().code());
                throw e;
            }
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                Exception ex) {
        AuditLog audit = annotation(handler);
        AuditContext ctx = AuditContext.get(request);
        if (audit == null || ctx == null || ctx.recorded()) {
            return;
        }
        Object handledError = request.getAttribute(GlobalExceptionHandler.ERROR_CODE_ATTRIBUTE);
        // 응답을 이미 보낸 뒤 실패하면 상태 코드는 200 으로 남는다 - 처리된 오류 코드가 있으면 실패
        boolean success = ex == null && response.getStatus() < 400 && ctx.failureCode() == null && handledError == null;
        Object errorCode = ctx.failureCode() != null ? ctx.failureCode() : handledError;
        record(request, audit, ctx, success ? AuditResult.SUCCESS : AuditResult.FAILURE,
                success || errorCode == null ? null : errorCode.toString());
    }

    private void record(HttpServletRequest request, AuditLog audit, AuditContext ctx, AuditResult result,
                        String errorCode) {
        ctx.markRecorded();
        String targetType = ctx.targetType() != null ? ctx.targetType() : blankToNull(audit.targetType());
        String targetIds = ctx.targetList() != null ? joinTargets(ctx.targetList()) : pathTarget(request, audit);
        String detail = ctx.detailValue() != null ? ctx.detailValue() : queryString(request);
        writer.write(AuditEvents.fromRequest(request, ctx, audit.action(), targetType, targetIds, result, errorCode,
                detail));
    }

    /** 대상 식별자 쉼표 연결 - 최대 {@link #MAX_TARGETS}개, 넘으면 끝에 ",..." */
    static String joinTargets(Collection<?> ids) {
        if (ids.isEmpty()) {
            return null;
        }
        String joined = ids.stream().limit(MAX_TARGETS).map(String::valueOf).collect(Collectors.joining(","));
        return ids.size() > MAX_TARGETS ? joined + ",..." : joined;
    }

    private static String pathTarget(HttpServletRequest request, AuditLog audit) {
        if (!StringUtils.hasText(audit.target())) {
            return null;
        }
        Object vars = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (vars instanceof Map<?, ?> map && map.get(audit.target()) != null) {
            return String.valueOf(map.get(audit.target()));
        }
        return null;
    }

    /**
     * 쿼리 문자열을 파라미터별로 디코드해 보기 쉽게 남긴다. 이름이 비밀값처럼 보이면(password·token·secret·key) 값을 지운다 -
     * 통째로 디코드한 뒤 마스킹하면 값 안의 %26(&)·%20(공백) 뒤가 마스킹을 빠져나간다.
     */
    static String queryString(HttpServletRequest request) {
        String query = request.getQueryString();
        if (query == null || query.isEmpty()) {
            return null;
        }
        return Arrays.stream(query.split("&"))
                .filter(pair -> !pair.isEmpty())
                .map(AuditLogInterceptor::safePair)
                .collect(Collectors.joining("&"));
    }

    private static String safePair(String pair) {
        int eq = pair.indexOf('=');
        String name = decode(eq < 0 ? pair : pair.substring(0, eq));
        if (eq < 0) {
            return name;
        }
        return name + "=" + (MaskingUtils.isSecretName(name) ? "****" : decode(pair.substring(eq + 1)));
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return value;
        }
    }

    private static AuditLog annotation(Object handler) {
        return handler instanceof HandlerMethod method ? method.getMethodAnnotation(AuditLog.class) : null;
    }

    private static String blankToNull(String value) {
        return StringUtils.hasText(value) ? value : null;
    }
}
