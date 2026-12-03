package com.fde.template.batch;

import java.util.Map;

import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParameters;

/**
 * 관리자 API 로 수동 실행할 수 있는 배치 (POST /api/admin/batch/{name}[/async]).
 * 이 인터페이스를 구현한 빈으로 등록한 Job 만 실행된다 (등록하지 않은 Job 은 404).
 */
public interface ManualBatchJob {

    /** URL 경로 이름 (예: "notice-archive"). 빈 사이에 중복되면 기동 실패 */
    String name();

    Job job();

    /**
     * 요청 query string 을 Job 파라미터로 바꾼다. 실행 전에 요청 스레드에서 호출된다.
     * 잘못된 값은 {@code throw new BusinessException(CommonErrorCode.INVALID_INPUT)} (400)
     */
    JobParameters parameters(Map<String, String> query);
}
