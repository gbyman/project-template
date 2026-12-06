package com.project.template.batch;

import java.util.List;
import java.util.Map;

import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParameters;

/**
 * 관리자 화면·API 로 수동 실행할 수 있는 배치 (POST /api/admin/batch/{name}[/async]).
 * 이 인터페이스를 구현한 빈으로 등록한 Job 만 실행된다 (등록하지 않은 Job 은 404).
 * <p>
 * 입력값은 {@link #parameterSpecs()} 로 선언한다 - 화면이 실행 폼을 만들고 백엔드가 같은 규칙으로 검사한다.
 * <pre>
 * public List&lt;BatchParam&gt; parameterSpecs() {
 *     return List.of(BatchParam.longParam("retentionDays", "보관 기간(일)", "설명", 365L, 1L, 3650L));
 * }
 * </pre>
 */
public interface ManualBatchJob {

    /** URL 경로 이름 (예: "order-sync"). 빈 사이에 중복되면 기동 실패 */
    String name();

    Job job();

    /** 화면 표시 이름 */
    default String label() {
        return name();
    }

    /** 화면 설명 */
    default String description() {
        return "";
    }

    /** 입력값 선언 (없으면 입력값 없이 실행). 잘못된 선언은 기동 실패 */
    default List<BatchParam> parameterSpecs() {
        return List.of();
    }

    /**
     * 요청 query string 을 Job 파라미터로 바꾼다. 실행 전에 요청 스레드에서 호출된다.
     * 기본 구현은 {@link #parameterSpecs()} 선언으로 검사·변환한다. 직접 구현하면 화면에는 입력 칸이 나오지 않는다
     * (잘못된 값은 {@code throw new BusinessException(CommonErrorCode.INVALID_INPUT, field, reason)} → 400).
     */
    default JobParameters parameters(Map<String, String> query) {
        return BatchParams.convert(parameterSpecs(), query);
    }
}
