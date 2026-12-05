package com.fde.template.batch;

import static com.fde.template.common.api.ApiResponse.ok;

import java.util.Map;

import com.fde.template.batch.BatchJobRunner.BatchResult;
import com.fde.template.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 수동 배치 실행 (/api/admin/** = ADMIN 전용, SecurityConfig).
 * 운영 중 "지금 한 번 돌려주세요" 요청 대응용. {@link ManualBatchJob} 빈으로 등록한 Job 만 이름으로 실행한다.
 */
@Tag(name = "Admin - Batch", description = "배치 수동 실행 (ADMIN)")
@RestController
@RequestMapping("/api/admin/batch")
public class BatchAdminController {

    private final BatchJobRunner runner;
    private final ManualBatchJobRegistry registry;
    private final AsyncTaskExecutor taskExecutor;

    public BatchAdminController(BatchJobRunner runner,
                                ManualBatchJobRegistry registry,
                                @Qualifier("applicationTaskExecutor") AsyncTaskExecutor taskExecutor) {
        this.runner = runner;
        this.registry = registry;
        this.taskExecutor = taskExecutor;
    }

    @Operation(summary = "등록된 배치 동기 실행 (결과 반환). 파라미터는 query string")
    @PostMapping("/{name}")
    public ApiResponse<BatchResult> run(@PathVariable String name, @RequestParam Map<String, String> query) {
        ManualBatchJob job = registry.get(name);
        return ok(runner.run(job.job(), new JobParametersBuilder(job.parameters(query))));
    }

    @Operation(summary = "등록된 배치 비동기 실행 (즉시 202 반환, 결과는 로그/배치 메타테이블 확인)")
    @PostMapping("/{name}/async")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<Void> runAsync(@PathVariable String name, @RequestParam Map<String, String> query) {
        // 이름·파라미터 검증은 요청 스레드에서 먼저 (잘못된 요청에 202 를 주지 않는다)
        ManualBatchJob job = registry.get(name);
        JobParametersBuilder params = new JobParametersBuilder(job.parameters(query));
        // applicationTaskExecutor 는 MdcTaskDecorator 가 적용되어 traceId 가 배치 로그까지 이어진다
        taskExecutor.execute(() -> runner.run(job.job(), params));
        return ok();
    }
}
