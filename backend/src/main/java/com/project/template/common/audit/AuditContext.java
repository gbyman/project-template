package com.project.template.common.audit;

import java.util.Collection;
import java.util.List;

import com.project.template.common.api.PageQuery;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * 감사 기록에 넣을 값 (요청 단위). {@code @AuditLog} 가 붙은 요청에서만 동작하고, 그 밖에서는 아무것도 하지 않는다.
 * <pre>
 * PageResponse&lt;UserRow&gt; page = service.search(cond, query);
 * AuditContext.targets(page.content().stream().map(UserRow::loginId).toList());   // 타입은 @AuditLog(targetType), 건수 = 대상 수
 * AuditContext.actor(request.loginId());   // 로그인처럼 인증 전 요청의 행위자
 * </pre>
 */
public final class AuditContext {

    private static final String ATTRIBUTE = AuditContext.class.getName();

    private String targetType;
    private List<String> targets;
    private Integer count;
    private String detail;
    private Long actorId;
    private String actorLoginId;
    private String actorRole;
    private String reason;
    private boolean recorded;
    private String failureCode;

    private AuditContext() {
    }

    /** 감사 기록에 남기는 대상 식별자 수 - 넘으면 앞 {@value}개 뒤에 ",..." (건수는 count 로 따로 남긴다) */
    public static final int MAX_TARGETS = PageQuery.MAX_SIZE;

    /** 대상 식별자 - 타입은 {@code @AuditLog(targetType)} (건수는 기본으로 ids 수) */
    public static void targets(Collection<?> ids) {
        targets(null, ids);
    }

    /** 대상 식별자 + 타입 (같은 API 에서 타입이 상황마다 다를 때). type 이 null 이면 {@code @AuditLog(targetType)} */
    public static void targets(String type, Collection<?> ids) {
        current(ctx -> {
            ctx.targetType = type;
            ctx.targets = ids.stream().map(String::valueOf).toList();
        });
    }

    public static void count(int count) {
        current(ctx -> ctx.count = count);
    }

    /** 상세 (마스킹 후 1000자로 저장). 없으면 쿼리 문자열 */
    public static void detail(String detail) {
        current(ctx -> ctx.detail = detail);
    }

    /** 인증 전 요청(로그인 등)의 행위자 아이디 */
    public static void actor(String loginId) {
        current(ctx -> ctx.actorLoginId = loginId);
    }

    public static void actor(Long id, String loginId, String role) {
        current(ctx -> {
            ctx.actorId = id;
            ctx.actorLoginId = loginId;
            ctx.actorRole = role;
        });
    }

    /** 이 요청이 {@code @AuditLog} API 로 기록되는 중인지 (그러면 실패도 그 기록에 남는다) */
    public static boolean isAudited(HttpServletRequest request) {
        return get(request) != null;
    }

    /**
     * 응답은 성공(2xx)이지만 결과는 실패인 경우 (예: 배치가 FAILED 로 끝남) - 감사 기록을 FAILURE + 이 코드로 남긴다
     */
    public static void failure(String errorCode) {
        current(ctx -> ctx.failureCode = errorCode);
    }

    static AuditContext begin(HttpServletRequest request) {
        AuditContext ctx = new AuditContext();
        request.setAttribute(ATTRIBUTE, ctx);
        return ctx;
    }

    static AuditContext get(HttpServletRequest request) {
        Object value = request.getAttribute(ATTRIBUTE);
        return value instanceof AuditContext ctx ? ctx : null;
    }

    private static void current(java.util.function.Consumer<AuditContext> change) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null
                && attributes.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST) instanceof AuditContext ctx) {
            change.accept(ctx);
        }
    }

    String targetType() {
        return targetType;
    }

    List<String> targetList() {
        return targets;
    }

    Integer countValue() {
        return count != null ? count : (targets != null ? targets.size() : null);
    }

    String detailValue() {
        return detail;
    }

    Long actorId() {
        return actorId;
    }

    String actorLoginId() {
        return actorLoginId;
    }

    String actorRole() {
        return actorRole;
    }

    String reason() {
        return reason;
    }

    void reason(String value) {
        this.reason = value;
    }

    String failureCode() {
        return failureCode;
    }

    boolean recorded() {
        return recorded;
    }

    void markRecorded() {
        this.recorded = true;
    }
}
