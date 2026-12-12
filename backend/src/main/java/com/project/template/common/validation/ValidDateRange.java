package com.project.template.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import com.project.template.common.api.DateRangeCondition;
import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * {@link DateRangeCondition} 구현 DTO 의 기간 유효성 검증 ({@code [from, toExclusive)}).
 * <ul>
 *   <li>{@code from} 과 {@code toExclusive} 가 모두 있으면 {@code from < toExclusive} 여야 한다</li>
 *   <li>{@code maxDays > 0} 이면 두 날짜의 차이가 {@code maxDays} 일 이내여야 한다</li>
 * </ul>
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = DateRangeValidator.class)
public @interface ValidDateRange {

    /** 최대 허용 조회 일수. 0 이하이면 기간 상한을 두지 않는다 */
    int maxDays() default -1;

    String message() default "종료일은 시작일보다 뒤여야 합니다.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
