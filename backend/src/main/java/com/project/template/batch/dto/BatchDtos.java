package com.project.template.batch.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import com.project.template.batch.BatchParam;
import com.project.template.common.api.DateRangeCondition;
import com.project.template.common.validation.ValidDateRange;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import org.springframework.batch.core.BatchStatus;
import org.springframework.format.annotation.DateTimeFormat;

/** 배치 관리 DTO */
public final class BatchDtos {

    private BatchDtos() {
    }

    /** 실행 가능한 배치 (ManualBatchJob). jobName 은 Spring Batch Job 이름 (이력의 배치 이름) */
    public record BatchJobInfo(
            @Schema(requiredMode = REQUIRED) String name,
            @Schema(requiredMode = REQUIRED) String label,
            @Schema(requiredMode = REQUIRED) String description,
            @Schema(requiredMode = REQUIRED) String jobName,
            @Schema(requiredMode = REQUIRED) List<BatchParam> parameters,
            @Schema(requiredMode = REQUIRED) boolean running) {
    }

    /** 이력 검색 조건 (query string). 기간은 CREATE_TIME 기준 [from, toExclusive) */
    @ValidDateRange
    public record BatchExecutionSearch(
            @Size(max = 100) String jobName,
            BatchStatus status,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toExclusive) implements DateRangeCondition {
    }

    /**
     * 이력 행. manualName 은 jobName 이 등록된 ManualBatchJob 이면 그 이름(다시 실행 가능), requestedBy 는 수동 실행자(정기 실행은 null),
     * parameters 는 requestedAt·requestedBy 를 뺀 실행 값(문자열), elapsedMs 는 시작·끝이 모두 있을 때만
     */
    public record BatchExecutionRow(
            @Schema(requiredMode = REQUIRED) long id,
            @Schema(requiredMode = REQUIRED) String jobName,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String manualName,
            @Schema(requiredMode = REQUIRED) String status,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String exitCode,
            @Schema(requiredMode = REQUIRED) LocalDateTime createTime,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) LocalDateTime startTime,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) LocalDateTime endTime,
            @Schema(requiredMode = REQUIRED, types = {"integer", "null"}) Long elapsedMs,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String requestedBy,
            @Schema(requiredMode = REQUIRED) Map<String, String> parameters) {
    }

    /** 단계별 결과. skipCount = 읽기·처리·쓰기 건너뜀 합 */
    public record BatchStepRow(
            @Schema(requiredMode = REQUIRED) String name,
            @Schema(requiredMode = REQUIRED) String status,
            @Schema(requiredMode = REQUIRED) long readCount,
            @Schema(requiredMode = REQUIRED) long writeCount,
            @Schema(requiredMode = REQUIRED) long filterCount,
            @Schema(requiredMode = REQUIRED) long skipCount,
            @Schema(requiredMode = REQUIRED) long commitCount,
            @Schema(requiredMode = REQUIRED) long rollbackCount,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) LocalDateTime startTime,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) LocalDateTime endTime,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String exitMessage) {
    }

    /** 실행 상세. lastUpdated = 실행·단계 LAST_UPDATED 중 최신 (멈춘 실행 판단 근거) */
    public record BatchExecutionDetail(
            @Schema(requiredMode = REQUIRED) BatchExecutionRow execution,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String exitMessage,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) LocalDateTime lastUpdated,
            @Schema(requiredMode = REQUIRED) List<BatchStepRow> steps) {
    }
}
