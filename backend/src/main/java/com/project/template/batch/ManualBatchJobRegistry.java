package com.project.template.batch;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import org.springframework.stereotype.Component;

/** 등록된 {@link ManualBatchJob} 찾기. 이름 중복·잘못된 입력값 선언은 기동 실패 */
@Component
public class ManualBatchJobRegistry {

    private final Map<String, ManualBatchJob> byName = new HashMap<>();
    private final List<ManualBatchJob> sorted;

    public ManualBatchJobRegistry(List<ManualBatchJob> manualJobs) {
        for (ManualBatchJob job : manualJobs) {
            if (byName.putIfAbsent(job.name(), job) != null) {
                throw new IllegalStateException("ManualBatchJob 이름 중복: " + job.name());
            }
            BatchParams.validateSpecs(job.name(), job.parameterSpecs());
        }
        sorted = manualJobs.stream().sorted(Comparator.comparing(ManualBatchJob::name)).toList();
    }

    /** 없으면 404 */
    public ManualBatchJob get(String name) {
        ManualBatchJob job = byName.get(name);
        if (job == null) {
            throw new BusinessException(CommonErrorCode.NOT_FOUND);
        }
        return job;
    }

    /** Spring Batch Job 이름(이력의 JOB_NAME)으로 찾기 */
    public Optional<ManualBatchJob> findByJobName(String jobName) {
        return sorted.stream().filter(j -> j.job().getName().equals(jobName)).findFirst();
    }

    /** 이름순 */
    public List<ManualBatchJob> all() {
        return sorted;
    }
}
