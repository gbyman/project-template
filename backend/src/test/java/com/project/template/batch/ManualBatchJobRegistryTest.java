package com.project.template.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.mockito.Mockito;

/** 수동 실행 배치 레지스트리 - 이름 중복·선언 검증은 기동 시점에 실패 */
class ManualBatchJobRegistryTest {

    private static Job job(String jobName) {
        Job job = Mockito.mock(Job.class);
        Mockito.when(job.getName()).thenReturn(jobName);
        return job;
    }

    private static ManualBatchJob named(String name, String jobName, List<BatchParam> specs) {
        Job job = job(jobName);
        return new ManualBatchJob() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public Job job() {
                return job;
            }

            @Override
            public List<BatchParam> parameterSpecs() {
                return specs;
            }
        };
    }

    @Test
    void duplicateNames_failAtStartup() {
        assertThatThrownBy(() -> new ManualBatchJobRegistry(List.of(named("dup", "a", List.of()), named("dup", "b", List.of()))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("dup");
    }

    @Test
    void invalidSpecs_failAtStartup() {
        assertThatThrownBy(() -> new ManualBatchJobRegistry(List.of(
                named("bad", "badJob", List.of(BatchParam.stringParam("requestedBy", "x", "", false, null))))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("bad");
    }

    @Test
    void findsByNameAndJobName() {
        var registry = new ManualBatchJobRegistry(List.of(named("zeta", "zetaJob", List.of()), named("alpha", "alphaJob", List.of())));
        assertThat(registry.get("alpha").name()).isEqualTo("alpha");
        assertThat(registry.findByJobName("zetaJob")).map(ManualBatchJob::name).contains("zeta");
        assertThat(registry.findByJobName("nope")).isEmpty();
        assertThat(registry.all()).extracting(ManualBatchJob::name).containsExactly("alpha", "zeta");
    }

    @Test
    void unknownNameIsNotFound() {
        var registry = new ManualBatchJobRegistry(List.of());
        assertThatThrownBy(() -> registry.get("nope"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND));
    }

    @Test
    void defaultParametersUseDeclaredSpecs() {
        ManualBatchJob declared = named("d", "dJob", List.of(BatchParam.longParam("count", "횟수", "", 1L, 1L, null)));
        assertThat(declared.parameters(Map.of()).getLong("count")).isEqualTo(1L);
        assertThat(declared.label()).isEqualTo("d");
        assertThat(declared.description()).isEmpty();
    }

    @Test
    void legacyParametersOverrideStillWorks() {
        Job job = job("legacyJob");
        ManualBatchJob legacy = new ManualBatchJob() {
            @Override
            public String name() {
                return "legacy";
            }

            @Override
            public Job job() {
                return job;
            }

            @Override
            public JobParameters parameters(Map<String, String> query) {
                return new JobParametersBuilder().addString("raw", query.getOrDefault("raw", "x")).toJobParameters();
            }
        };
        var registry = new ManualBatchJobRegistry(List.of(legacy));
        assertThat(registry.get("legacy").parameterSpecs()).isEmpty();
        assertThat(registry.get("legacy").parameters(Map.of("raw", "y")).getString("raw")).isEqualTo("y");
    }
}
