package com.project.template.common.api;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.project.template.common.util.DateTimeUtils;

/**
 * 기간 검색 조건 [from, toExclusive). 검색 record 가 구현하면 TIMESTAMP 비교용 값을 MyBatis 에서 바로 쓸 수 있다.
 * <pre>
 * public record XxxSearch(String keyword, LocalDate from, LocalDate toExclusive) implements DateRangeCondition {}
 * AND t.created_at &gt;= #{cond.fromDateTime} AND t.created_at &lt; #{cond.toExclusiveDateTime}
 * </pre>
 */
public interface DateRangeCondition {

    LocalDate from();

    LocalDate toExclusive();

    /** from 0시 (null 이면 null) */
    default LocalDateTime fromDateTime() {
        return DateTimeUtils.startOfDay(from());
    }

    /** toExclusive 0시 (null 이면 null) */
    default LocalDateTime toExclusiveDateTime() {
        return DateTimeUtils.startOfDay(toExclusive());
    }
}
