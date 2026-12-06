package com.project.template.batch;

import static com.project.template.common.api.ApiResponse.ok;

import java.util.List;
import java.util.Map;

import com.project.template.batch.BatchAdminService.Prepared;
import com.project.template.batch.BatchJobRunner.BatchResult;
import com.project.template.batch.dto.BatchDtos.BatchExecutionDetail;
import com.project.template.batch.dto.BatchDtos.BatchExecutionRow;
import com.project.template.batch.dto.BatchDtos.BatchExecutionSearch;
import com.project.template.batch.dto.BatchDtos.BatchJobInfo;
import com.project.template.common.api.PageQuery;
import com.project.template.common.api.PageResponse;
import com.project.template.common.api.ApiResponse;
import com.project.template.common.audit.AuditActions;
import com.project.template.common.audit.AuditLog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 수동 배치 실행 (/api/admin/** = ADMIN 전용, SecurityConfig).
 * 운영 중 "지금 한 번 돌려주세요" 요청 대응용. {@link ManualBatchJob} 빈으로 등록한 Job 만 이름으로 실행한다.
 * 실행·정리는 요청자를 DB 에서 다시 확인하고, 같은 배치가 실행 중이면 409 B001.
 */
@Tag(name = "Admin - Batch", description = "배치 수동 실행 (ADMIN)")
@RestController
@RequestMapping("/api/admin/batch")
public class BatchAdminController {

    private final BatchJobRunner runner;
    private final BatchAdminService batchAdminService;
    private final AsyncTaskExecutor taskExecutor;

    public BatchAdminController(BatchJobRunner runner,
                                BatchAdminService batchAdminService,
                                @Qualifier("applicationTaskExecutor") AsyncTaskExecutor taskExecutor) {
        this.runner = runner;
        this.batchAdminService = batchAdminService;
        this.taskExecutor = taskExecutor;
    }

    @Operation(summary = "실행 가능한 배치 목록 (입력값 선언·실행 중 여부)")
    @GetMapping("/jobs")
    public ApiResponse<List<BatchJobInfo>> jobs() {
        return ok(batchAdminService.jobs());
    }

    @Operation(summary = "등록된 배치 동기 실행 (결과 반환). 파라미터는 query string")
    @AuditLog(action = AuditActions.BATCH_RUN, targetType = "BATCH_JOB", target = "name")
    @PostMapping("/{name}")
    public ApiResponse<BatchResult> run(@PathVariable String name, @RequestParam Map<String, String> query) {
        Prepared prepared = batchAdminService.prepare(name, query);
        return ok(runner.run(prepared.job(), prepared.params()));
    }

    @Operation(summary = "등록된 배치 비동기 실행 (즉시 202 반환, 결과는 로그/배치 메타테이블 확인)")
    @AuditLog(action = AuditActions.BATCH_RUN, targetType = "BATCH_JOB", target = "name")
    @PostMapping("/{name}/async")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<Void> runAsync(@PathVariable String name, @RequestParam Map<String, String> query) {
        // 권한·이름·파라미터·중복 실행 검사는 요청 스레드에서 먼저 (잘못된 요청에 202 를 주지 않는다)
        Prepared prepared = batchAdminService.prepare(name, query);
        // applicationTaskExecutor 는 MdcTaskDecorator 가 적용되어 traceId 가 배치 로그까지 이어진다
        taskExecutor.execute(() -> runner.run(prepared.job(), prepared.params()));
        return ok();
    }

    @Operation(summary = "이력에 있는 배치 이름 (이력 검색 필터용, 정기 전용 배치 포함)")
    @GetMapping("/job-names")
    public ApiResponse<List<String>> jobNames() {
        return ok(batchAdminService.jobNames());
    }

    @Operation(summary = "실행 이력 (정기·수동, 최신순). 기간은 [from, toExclusive)")
    @GetMapping("/executions")
    public ApiResponse<PageResponse<BatchExecutionRow>> executions(@ModelAttribute BatchExecutionSearch cond,
                                                                   @ModelAttribute PageQuery page) {
        return ok(batchAdminService.executions(cond, page));
    }

    @Operation(summary = "실행 상세 (단계별 결과·실패 메시지·마지막 갱신)")
    @GetMapping("/executions/{id}")
    public ApiResponse<BatchExecutionDetail> execution(@PathVariable long id) {
        return ok(batchAdminService.execution(id));
    }

    @Operation(summary = "멈춘 실행 정리", description = "서버가 도중에 멈춰 실행 중으로 남은 실행을 FAILED 로 정리한다. 끝난 실행은 409 B002")
    @AuditLog(action = AuditActions.BATCH_RECOVER, targetType = "BATCH_EXECUTION", target = "id")
    @PostMapping("/executions/{id}/recover")
    public ApiResponse<Void> recover(@PathVariable long id) {
        batchAdminService.recover(id);
        return ok();
    }
}
