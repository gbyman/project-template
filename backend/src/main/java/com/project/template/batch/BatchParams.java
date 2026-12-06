package com.project.template.batch;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;

/**
 * {@link BatchParam} 선언으로 요청 값(query string)을 검사·변환한다. 문구는 프론트 features/batch-admin/paramSchema.ts 와 같다.
 * 위반은 400 C001 + fieldErrors[0] (입력값 이름, 문구). 변환한 값은 식별(identifying) 파라미터다.
 */
public final class BatchParams {

    /** BatchJobRunner·BatchAdminService 가 붙이는 값 - 배치가 선언할 수 없다 */
    public static final String REQUESTED_AT = "requestedAt";
    public static final String REQUESTED_BY = "requestedBy";
    public static final Set<String> RESERVED = Set.of(REQUESTED_AT, REQUESTED_BY);

    static final int MAX_STRING_LENGTH = 200;

    private BatchParams() {
    }

    public static JobParameters convert(List<BatchParam> specs, Map<String, String> query) {
        Set<String> declared = new HashSet<>();
        specs.forEach(s -> declared.add(s.name()));
        for (String key : query.keySet()) {
            if (!declared.contains(key)) {
                throw invalid(key, "알 수 없는 입력값입니다.");
            }
        }
        JobParametersBuilder builder = new JobParametersBuilder();
        for (BatchParam spec : specs) {
            String value = blankToNull(query.get(spec.name()));
            if (value == null) {
                value = spec.defaultValue();
            }
            if (value == null) {
                if (spec.required()) {
                    throw invalid(spec.name(), "필수 값입니다.");
                }
                continue;
            }
            add(builder, spec, value);
        }
        return builder.toJobParameters();
    }

    /** 기동 시 선언 검증 - 잘못된 선언은 실행 시점이 아니라 배포 시점에 드러나게 한다 */
    public static void validateSpecs(String jobName, List<BatchParam> specs) {
        Set<String> names = new HashSet<>();
        for (BatchParam spec : specs) {
            String where = "ManualBatchJob " + jobName + " 의 입력값 " + spec.name() + ": ";
            if (spec.name() == null || spec.name().isBlank() || spec.type() == null) {
                throw new IllegalStateException(where + "이름과 형식이 필요합니다.");
            }
            if (RESERVED.contains(spec.name())) {
                throw new IllegalStateException(where + "예약된 이름입니다 " + RESERVED);
            }
            if (!names.add(spec.name())) {
                throw new IllegalStateException(where + "이름이 중복됩니다.");
            }
            if (spec.type() != BatchParam.Type.LONG && (spec.min() != null || spec.max() != null)) {
                throw new IllegalStateException(where + "min/max 는 LONG 에만 쓸 수 있습니다.");
            }
            if (spec.defaultValue() != null) {
                try {
                    add(new JobParametersBuilder(), spec, spec.defaultValue());
                } catch (BusinessException e) {
                    throw new IllegalStateException(where + "기본값이 규칙에 맞지 않습니다 - " + e.getFieldErrors().get(0).reason());
                }
            }
        }
    }

    private static void add(JobParametersBuilder builder, BatchParam spec, String raw) {
        String value = raw.strip();
        switch (spec.type()) {
            case STRING -> {
                if (value.length() > MAX_STRING_LENGTH) {
                    throw invalid(spec.name(), MAX_STRING_LENGTH + "자 이하여야 합니다.");
                }
                builder.addString(spec.name(), value);
            }
            case LONG -> builder.addLong(spec.name(), parseLong(spec, value));
            case DATE -> builder.addLocalDate(spec.name(), parseDate(spec, value));
        }
    }

    private static long parseLong(BatchParam spec, String value) {
        long n;
        try {
            n = Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw invalid(spec.name(), "정수를 입력하세요.");
        }
        boolean belowMin = spec.min() != null && n < spec.min();
        boolean aboveMax = spec.max() != null && n > spec.max();
        if (belowMin || aboveMax) {
            throw invalid(spec.name(), rangeMessage(spec.min(), spec.max()));
        }
        return n;
    }

    private static String rangeMessage(Long min, Long max) {
        if (min != null && max != null) {
            return min + "~" + max + " 사이여야 합니다.";
        }
        return min != null ? min + " 이상이어야 합니다." : max + " 이하여야 합니다.";
    }

    private static LocalDate parseDate(BatchParam spec, String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw invalid(spec.name(), "날짜 형식(yyyy-MM-dd)이 아닙니다.");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static BusinessException invalid(String field, String reason) {
        return new BusinessException(CommonErrorCode.INVALID_INPUT, field, reason);
    }
}
