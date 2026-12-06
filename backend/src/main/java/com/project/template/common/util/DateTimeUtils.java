package com.project.template.common.util;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/**
 * 날짜/시간 유틸. 시간 정책: 애플리케이션 전체 KST(Asia/Seoul) 기준 LocalDateTime.
 * 외부 시스템(UTC 기반 API, 글로벌 고객)과 주고받을 때만 Instant/OffsetDateTime 으로 변환한다.
 */
public final class DateTimeUtils {

    public static final ZoneId KST = ZoneId.of("Asia/Seoul");

    public static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    public static final DateTimeFormatter DATE_COMPACT = DateTimeFormatter.ofPattern("yyyyMMdd");
    public static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    public static final DateTimeFormatter DATE_TIME_COMPACT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private DateTimeUtils() {
    }

    public static LocalDateTime now() {
        return LocalDateTime.now(KST);
    }

    public static LocalDate today() {
        return LocalDate.now(KST);
    }

    public static String format(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.format(DATE_TIME);
    }

    public static String format(LocalDate date) {
        return date == null ? null : date.format(DATE);
    }

    /** "yyyy-MM-dd" 또는 "yyyyMMdd" 둘 다 허용 */
    public static LocalDate parseDate(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String t = text.strip();
        try {
            return t.length() == 8 ? LocalDate.parse(t, DATE_COMPACT) : LocalDate.parse(t, DATE);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("날짜 형식이 올바르지 않습니다: " + text, e);
        }
    }

    /** 검색 조건용: 날짜 → 해당일 00:00:00 */
    public static LocalDateTime startOfDay(LocalDate date) {
        return date == null ? null : date.atStartOfDay();
    }

    /**
     * 검색 조건용: 날짜 → 다음날 00:00:00 (exclusive).
     * SQL 은 {@code created_at >= :from AND created_at < :toExclusive} 로 작성 (23:59:59.999 문제 회피).
     */
    public static LocalDateTime endOfDayExclusive(LocalDate date) {
        return date == null ? null : date.plusDays(1).atStartOfDay();
    }

    public static LocalDateTime toKst(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, KST);
    }

    public static Instant toInstant(LocalDateTime kstDateTime) {
        return kstDateTime == null ? null : kstDateTime.atZone(KST).toInstant();
    }

    public static long daysBetween(LocalDate from, LocalDate to) {
        return ChronoUnit.DAYS.between(from, to);
    }

    public static boolean isWeekend(LocalDate date) {
        DayOfWeek d = date.getDayOfWeek();
        return d == DayOfWeek.SATURDAY || d == DayOfWeek.SUNDAY;
    }

    /** 영업일 더하기 (주말 제외. 공휴일은 고객사 휴일 테이블과 연동 필요) */
    public static LocalDate plusBusinessDays(LocalDate date, int days) {
        LocalDate result = date;
        int added = 0;
        while (added < days) {
            result = result.plusDays(1);
            if (!isWeekend(result)) {
                added++;
            }
        }
        return result;
    }

    public static boolean isBetween(LocalTime time, LocalTime start, LocalTime end) {
        return !time.isBefore(start) && time.isBefore(end);
    }
}
