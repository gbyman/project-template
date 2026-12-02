package com.fde.template.batch;

import static com.fde.template.common.api.ApiResponse.ok;

import com.fde.template.batch.BatchJobRunner.BatchResult;
import com.fde.template.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 수동 배치 실행 (/api/admin/** = ADMIN 전용, SecurityConfig).
 * 운영 중 "지금 한 번 돌려주세요" 요청 대응용.
 */
@Tag(name = "Admin - Batch", description = "배치 수동 실행 (ADMIN)")
@RestController
@RequestMapping("/api/admin/batch")
public class BatchAdminController {

    private final BatchJobRunner runner;
    private final Job noticeArchiveJob;
    private final AsyncTaskExecutor taskExecutor;

    public BatchAdminController(BatchJobRunner runner,
                                @Qualifier("noticeArchiveJob") Job noticeArchiveJob,
                                @Qualifier("applicationTaskExecutor") AsyncTaskExecutor taskExecutor) {
        this.runner = runner;
        this.noticeArchiveJob = noticeArchiveJob;
        this.taskExecutor = taskExecutor;
    }

    @Operation(summary = "공지 보관 배치 동기 실행 (결과 반환)")
    @PostMapping("/notice-archive")
    public ApiResponse<BatchResult> runNoticeArchive(
            @RequestParam(defaultValue = "365") @Min(1) @Max(3650) long retentionDays) {
        return ok(runner.run(noticeArchiveJob,
                new JobParametersBuilder().addLong("retentionDays", retentionDays)));
    }

    @Operation(summary = "공지 보관 배치 비동기 실행 (즉시 202 반환, 결과는 로그/배치 메타테이블 확인)")
    @PostMapping("/notice-archive/async")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<Void> runNoticeArchiveAsync(
            @RequestParam(defaultValue = "365") @Min(1) @Max(3650) long retentionDays) {
        // applicationTaskExecutor 는 MdcTaskDecorator 가 적용되어 traceId 가 배치 로그까지 이어진다
        taskExecutor.execute(() -> runner.run(noticeArchiveJob,
                new JobParametersBuilder().addLong("retentionDays", retentionDays)));
        return ok();
    }
}
