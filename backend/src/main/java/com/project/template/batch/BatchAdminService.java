package com.project.template.batch;

import java.time.Duration;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.project.template.batch.dto.BatchDtos.BatchExecutionDetail;
import com.project.template.batch.dto.BatchDtos.BatchExecutionRow;
import com.project.template.batch.dto.BatchDtos.BatchExecutionSearch;
import com.project.template.batch.dto.BatchDtos.BatchJobInfo;
import com.project.template.batch.mapper.BatchQueryMapper;
import com.project.template.batch.mapper.BatchQueryMapper.ExecutionRecord;
import com.project.template.batch.mapper.BatchQueryMapper.ParamRecord;
import com.project.template.common.api.PageQuery;
import com.project.template.common.api.PageResponse;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.user.ActiveAdminGuard;
import com.project.template.user.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.stereotype.Service;

/**
 * 관리자 배치 실행 준비·목록·멈춘 실행 정리 (호출 권한은 SecurityConfig 의 /api/admin/** = ADMIN).
 * 실행·정리는 요청자를 DB 에서 다시 확인한다 ({@link ActiveAdminGuard}). 목록 조회는 토큰 역할만 본다.
 * <p>
 * Spring Batch 메타 테이블은 배치 자신의 트랜잭션으로 갱신되므로 이 서비스는 트랜잭션을 열지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BatchAdminService {

    /** 실행 중으로 보는 상태 (중복 실행 판정·정리 가능 판정) */
    static final Set<BatchStatus> RUNNING_STATUSES = EnumSet.of(BatchStatus.STARTING, BatchStatus.STARTED, BatchStatus.STOPPING);

    private final ManualBatchJobRegistry registry;
    private final ActiveAdminGuard activeAdminGuard;
    private final JobRepository jobRepository;
    private final JobOperator jobOperator;
    private final BatchQueryMapper batchQueryMapper;

    /** 실행할 Job 과 파라미터 (requestedBy 포함, requestedAt 은 BatchJobRunner 가 붙인다) */
    public record Prepared(Job job, JobParametersBuilder params) {
    }

    public List<BatchJobInfo> jobs() {
        return registry.all().stream()
                .map(j -> new BatchJobInfo(j.name(), j.label(), j.description(), j.job().getName(),
                        j.parameterSpecs(), isRunning(j.job().getName())))
                .toList();
    }

    /**
     * 요청 스레드에서 실행 전 검사: 요청자 확인(403) → 배치 찾기(404) → 입력값 변환(400) → 실행 중이면 409 B001.
     * 409 검사와 실제 시작 사이의 경합(동시에 두 요청이 통과)은 받아들인다 - 막으려면 분산 락이 필요하다.
     */
    public Prepared prepare(String name, Map<String, String> query) {
        User actor = activeAdminGuard.require();
        ManualBatchJob manual = registry.get(name);
        JobParametersBuilder params = new JobParametersBuilder(manual.parameters(query));
        if (isRunning(manual.job().getName())) {
            throw new BusinessException(BatchErrorCode.ALREADY_RUNNING);
        }
        params.addString(BatchParams.REQUESTED_BY, actor.getLoginId(), false);
        return new Prepared(manual.job(), params);
    }

    /**
     * 서버가 도중에 죽어 실행 중으로 남은 실행을 FAILED 로 정리한다 (그 뒤 같은 배치를 다시 실행할 수 있다).
     * 실제로 다른 서버에서 돌고 있는지는 관리자가 판단한다 (화면이 마지막 갱신 시각을 보여준다).
     */
    public void recover(long executionId) {
        User actor = activeAdminGuard.require();
        JobExecution execution = jobRepository.getJobExecution(executionId);
        if (execution == null) {
            throw new BusinessException(CommonErrorCode.NOT_FOUND);
        }
        if (!RUNNING_STATUSES.contains(execution.getStatus())) {
            throw new BusinessException(BatchErrorCode.NOT_RUNNING);
        }
        jobOperator.recover(execution);
        log.warn("[Batch] recovered executionId={} job={} by={}", executionId,
                execution.getJobInstance().getJobName(), actor.getLoginId());
    }

    /** 이력 검색 (정기·수동 모두, 최신순) */
    public PageResponse<BatchExecutionRow> executions(BatchExecutionSearch cond, PageQuery page) {
        List<ExecutionRecord> records = batchQueryMapper.search(cond, page.offset(), page.size());
        Map<Long, Map<String, String>> params = params(records.stream().map(ExecutionRecord::id).toList());
        List<BatchExecutionRow> rows = records.stream()
                .map(r -> toRow(r, params.getOrDefault(r.id(), Map.of())))
                .toList();
        return PageResponse.of(rows, page, batchQueryMapper.count(cond));
    }

    /** 실행 상세 (단계별 결과·실패 메시지·마지막 갱신). 없으면 404 */
    public BatchExecutionDetail execution(long id) {
        ExecutionRecord record = batchQueryMapper.findExecution(id);
        if (record == null) {
            throw new BusinessException(CommonErrorCode.NOT_FOUND);
        }
        BatchExecutionRow row = toRow(record, params(List.of(id)).getOrDefault(id, Map.of()));
        return new BatchExecutionDetail(row, record.exitMessage(), record.lastUpdated(), batchQueryMapper.findSteps(id));
    }

    /** 이력에 있는 배치 이름 (정기 전용 배치 포함) */
    public List<String> jobNames() {
        return batchQueryMapper.findJobNames();
    }

    private Map<Long, Map<String, String>> params(List<Long> executionIds) {
        if (executionIds.isEmpty()) {
            return Map.of();
        }
        return batchQueryMapper.findParams(executionIds).stream()
                .filter(p -> !BatchParams.RESERVED.contains(p.name()))
                .collect(Collectors.groupingBy(ParamRecord::executionId,
                        Collectors.toMap(ParamRecord::name, p -> p.value() == null ? "" : p.value(),
                                (a, b) -> b, LinkedHashMap::new)));
    }

    private BatchExecutionRow toRow(ExecutionRecord r, Map<String, String> params) {
        String manualName = registry.findByJobName(r.jobName()).map(ManualBatchJob::name).orElse(null);
        Long elapsedMs = r.startTime() != null && r.endTime() != null
                ? Duration.between(r.startTime(), r.endTime()).toMillis()
                : null;
        return new BatchExecutionRow(r.id(), r.jobName(), manualName, r.status(), r.exitCode(), r.createTime(),
                r.startTime(), r.endTime(), elapsedMs, r.requestedBy(), params);
    }

    private boolean isRunning(String jobName) {
        return !jobRepository.findRunningJobExecutions(jobName).isEmpty();
    }
}
