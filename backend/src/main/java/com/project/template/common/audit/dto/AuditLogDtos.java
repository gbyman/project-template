package com.project.template.common.audit.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.project.template.common.audit.AuditResult;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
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
            @Size(max = 50) String actor,
            @Size(max = 50) String action,
            AuditResult result,
            @Size(max = 100) String target) {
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
            @Schema(requiredMode = REQUIRED) Long id,
            @Schema(requiredMode = REQUIRED) LocalDateTime occurredAt,
            @Schema(requiredMode = REQUIRED) String actorLoginId,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String actorRole,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String clientIp,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String traceId,
            @Schema(requiredMode = REQUIRED) String action,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String targetType,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String targetIds,
            @Schema(requiredMode = REQUIRED, types = {"integer", "null"}) Integer targetCount,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String reason,
            @Schema(requiredMode = REQUIRED) String result,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String errorCode,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String detail) {
    }

    /** 무결성 확인 결과 - valid=false 면 firstBrokenId 부터 기록이 맞지 않는다 (변조·삭제) */
    public record AuditVerifyResult(
            @Schema(requiredMode = REQUIRED) long checked,
            @Schema(requiredMode = REQUIRED) boolean valid,
            @Schema(requiredMode = REQUIRED, types = {"integer", "null"}) Long firstBrokenId) {
    }
}
