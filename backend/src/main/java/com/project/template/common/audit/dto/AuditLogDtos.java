package com.project.template.common.audit.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.project.template.common.audit.AuditResult;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;

/** 감사 로그 조회 DTO */
public final class AuditLogDtos {

    private AuditLogDtos() {
    }

    /**
     * 검색 조건 (query string). 기간은 [from, toExclusive) 날짜 - from 없으면 최근 7일(오늘 포함), toExclusive 없으면 내일.
     * actor 는 아이디 정확히 일치, target 은 대상 식별자 부분 일치.
     */
    public record AuditLogSearch(
            @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @DateTimeFormat(iso = ISO.DATE) LocalDate toExclusive,
            String actor,
            String action,
            AuditResult result,
            String target) {
    }

    /** MyBatis 검색 파라미터 (기간 계산·LIKE 이스케이프 후) */
    public record AuditLogQuery(
            LocalDateTime from,
            LocalDateTime toExclusive,
            String actor,
            String action,
            String result,
            String targetPattern) {
    }

    /** 목록 행 (해시는 내려보내지 않는다) */
    public record AuditLogRow(
            Long id,
            LocalDateTime occurredAt,
            String actorLoginId,
            String actorRole,
            String clientIp,
            String traceId,
            String action,
            String targetType,
            String targetIds,
            Integer targetCount,
            String reason,
            String result,
            String errorCode,
            String detail) {
    }

    /** 무결성 확인 결과 - valid=false 면 firstBrokenId 부터 기록이 맞지 않는다 (변조·삭제) */
    public record AuditVerifyResult(long checked, boolean valid, Long firstBrokenId) {
    }
}
