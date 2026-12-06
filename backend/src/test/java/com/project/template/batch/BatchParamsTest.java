package com.project.template.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.batch.core.job.parameters.JobParameters;

/** 배치 입력값 선언(BatchParam)으로 요청 값을 검사·변환한다. 문구는 프론트 paramSchema.ts 와 같다 */
class BatchParamsTest {

    static final List<BatchParam> SPECS = List.of(
            BatchParam.longParam("days", "보관 기간", "", 365L, 1L, 3650L),
            BatchParam.dateParam("baseDate", "기준일", "", false),
            BatchParam.stringParam("memo", "메모", "", false, null));

    private static void assertRejected(List<BatchParam> specs, Map<String, String> query, String field, String reason) {
        assertThatThrownBy(() -> BatchParams.convert(specs, query))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_INPUT);
                    assertThat(e.getFieldErrors()).hasSize(1);
                    assertThat(e.getFieldErrors().get(0).field()).isEqualTo(field);
                    assertThat(e.getFieldErrors().get(0).reason()).isEqualTo(reason);
                });
    }

    @Test
    void appliesDefaultWhenMissingOrBlank() {
        assertThat(BatchParams.convert(SPECS, Map.of()).getLong("days")).isEqualTo(365L);
        assertThat(BatchParams.convert(SPECS, Map.of("days", "  ")).getLong("days")).isEqualTo(365L);
    }

    @Test
    void optionalWithoutDefaultIsOmitted() {
        JobParameters p = BatchParams.convert(SPECS, Map.of("memo", " "));
        assertThat(p.getParameter("memo")).isNull();
        assertThat(p.getParameter("baseDate")).isNull();
    }

    @Test
    void convertsTypesAsIdentifying() {
        JobParameters p = BatchParams.convert(SPECS, Map.of("days", " 30 ", "baseDate", "2026-12-01", "memo", " a "));
        assertThat(p.getLong("days")).isEqualTo(30L);
        assertThat(p.getLocalDate("baseDate")).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(p.getString("memo")).isEqualTo("a");
        assertThat(p.getParameter("days").identifying()).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "days|abc|정수를 입력하세요.",
            "days|99999999999999999999|정수를 입력하세요.",
            "days|0|1~3650 사이여야 합니다.",
            "days|3651|1~3650 사이여야 합니다.",
            "baseDate|2026-13-01|날짜 형식(yyyy-MM-dd)이 아닙니다.",
            "baseDate|20261201|날짜 형식(yyyy-MM-dd)이 아닙니다.",
            "unknownKey|1|알 수 없는 입력값입니다."})
    void rejectsWithFieldError(String field, String value, String reason) {
        assertRejected(SPECS, Map.of(field, value), field, reason);
    }

    @Test
    void requiredMissing() {
        List<BatchParam> specs = List.of(BatchParam.longParam("count", "횟수", "", null, null, null));
        assertRejected(specs, Map.of(), "count", "필수 값입니다.");
        assertRejected(specs, Map.of("count", ""), "count", "필수 값입니다.");
        assertRejected(List.of(BatchParam.dateParam("baseDate", "기준일", "", true)), Map.of(), "baseDate", "필수 값입니다.");
    }

    @Test
    void stringOver200() {
        assertThat(BatchParams.convert(SPECS, Map.of("memo", "x".repeat(200))).getString("memo")).hasSize(200);
        assertRejected(SPECS, Map.of("memo", "x".repeat(201)), "memo", "200자 이하여야 합니다.");
    }

    @Test
    void onlyMinOrMaxMessages() {
        assertRejected(List.of(BatchParam.longParam("n", "n", "", null, 5L, null)), Map.of("n", "4"), "n", "5 이상이어야 합니다.");
        assertRejected(List.of(BatchParam.longParam("n", "n", "", null, null, 9L)), Map.of("n", "10"), "n", "9 이하여야 합니다.");
    }

    @Test
    void longDefaultIsStoredAsStringAndRequiredFollowsDefault() {
        BatchParam p = BatchParam.longParam("count", "횟수", "", 1L, 1L, null);
        assertThat(p.defaultValue()).isEqualTo("1");
        assertThat(p.required()).isFalse();
        assertThat(BatchParam.longParam("count", "횟수", "", null, 1L, null).required()).isTrue();
    }

    @Test
    void validateSpecsRejectsReservedDuplicateAndBadDefault() {
        assertThatThrownBy(() -> BatchParams.validateSpecs("job-a",
                List.of(BatchParam.stringParam("requestedBy", "x", "", false, null))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("job-a").hasMessageContaining("requestedBy");
        assertThatThrownBy(() -> BatchParams.validateSpecs("job-a",
                List.of(BatchParam.stringParam("requestedAt", "x", "", false, null))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("requestedAt");
        assertThatThrownBy(() -> BatchParams.validateSpecs("job-a", List.of(
                BatchParam.longParam("n", "n", "", 1L, null, null), BatchParam.longParam("n", "n", "", 1L, null, null))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("n");
        assertThatThrownBy(() -> BatchParams.validateSpecs("job-a",
                List.of(BatchParam.longParam("days", "d", "", 0L, 1L, 10L))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("days");
        assertThatThrownBy(() -> BatchParams.validateSpecs("job-a",
                List.of(new BatchParam("memo", "m", "", BatchParam.Type.STRING, false, null, 1L, null))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("memo");
        BatchParams.validateSpecs("job-a", SPECS);
    }
}
