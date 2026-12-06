package com.project.template.common.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 감사 기록(개인정보 접속기록) 대상 API 표시. 요청이 끝난 뒤 결과(SUCCESS/FAILURE)와 함께 audit_log 에 한 행을 쓴다.
 * <pre>
 * &#64;AuditLog(action = AuditActions.USER_DISABLE, targetType = "USER", target = "loginId")
 * &#64;PostMapping("/{loginId}/disable")
 *
 * &#64;AuditLog(action = AuditActions.PERSONAL_DATA_DOWNLOAD, targetType = "USER", requireReason = true)
 * &#64;GetMapping("/excel")
 * </pre>
 * 목록처럼 대상이 결과에서 나오면 컨트롤러에서 {@link AuditContext#targets} 로 넣는다. 붙이는 기준은 docs/CONVENTIONS.md.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface AuditLog {

    /** 행위 코드 ({@link AuditActions}) */
    String action();

    /** 대상 종류 (USER, ATTACHMENT ...) */
    String targetType() default "";

    /** 대상 식별자를 담은 경로 변수 이름 */
    String target() default "";

    /** true 면 X-Access-Reason 헤더(사유)가 없을 때 핸들러 실행 전 400 */
    boolean requireReason() default false;
}
