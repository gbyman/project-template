package com.fde.template.batch;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParameters;

class BatchAdminControllerTest {

    private static ManualBatchJob named(String name) {
        return new ManualBatchJob() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public Job job() {
                return null;
            }

            @Override
            public JobParameters parameters(Map<String, String> query) {
                return new JobParameters();
            }
        };
    }

    @Test
    void duplicateNames_failAtStartup() {
        assertThatThrownBy(() -> new BatchAdminController(null, List.of(named("dup"), named("dup")), null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("dup");
    }
}
