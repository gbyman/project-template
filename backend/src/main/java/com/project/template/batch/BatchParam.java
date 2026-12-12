package com.project.template.batch;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 수동 실행 배치의 입력값 선언 - 화면이 이 선언으로 실행 폼을 만들고, 백엔드는 {@link BatchParams} 로 같은 규칙을 검사한다.
 * <pre>
 * BatchParam.longParam("retentionDays", "보관 기간(일)", "이 기간보다 오래된 공지를 보관합니다.", 365L, 1L, 3650L)
 * BatchParam.dateParam("baseDate", "기준일", "이 날짜의 데이터를 다시 처리합니다.", true)
 * </pre>
 *
 * @param defaultValue 값이 없을 때 쓰는 값 (문자열. LONG 은 숫자, DATE 는 yyyy-MM-dd). null 이면 기본값 없음
 * @param min          LONG 전용 최솟값 (포함). null 이면 제한 없음
 * @param max          LONG 전용 최댓값 (포함). null 이면 제한 없음
 */
public record BatchParam(
        @Schema(requiredMode = REQUIRED) String name,
        @Schema(requiredMode = REQUIRED) String label,
        @Schema(requiredMode = REQUIRED) String description,
        @Schema(requiredMode = REQUIRED) Type type,
        @Schema(requiredMode = REQUIRED) boolean required,
        @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String defaultValue,
        @Schema(requiredMode = REQUIRED, types = {"integer", "null"}) Long min,
        @Schema(requiredMode = REQUIRED, types = {"integer", "null"}) Long max) {

    public enum Type {
        STRING, LONG, DATE
    }

    /** 정수 입력값. 기본값이 없으면 필수 */
    public static BatchParam longParam(String name, String label, String description, Long defaultValue, Long min, Long max) {
        return new BatchParam(name, label, description, Type.LONG, defaultValue == null,
                defaultValue == null ? null : String.valueOf(defaultValue), min, max);
    }

    /** 날짜 입력값 (yyyy-MM-dd → LocalDate) */
    public static BatchParam dateParam(String name, String label, String description, boolean required) {
        return new BatchParam(name, label, description, Type.DATE, required, null, null, null);
    }

    /** 문자열 입력값 (앞뒤 공백 제거, 최대 200자) */
    public static BatchParam stringParam(String name, String label, String description, boolean required, String defaultValue) {
        return new BatchParam(name, label, description, Type.STRING, required, defaultValue, null, null);
    }
}
