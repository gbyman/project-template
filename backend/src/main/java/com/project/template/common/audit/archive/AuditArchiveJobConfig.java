package com.project.template.common.audit.archive;

import java.io.IOException;
import java.nio.file.Path;

import com.project.template.batch.ManualBatchJob;
import com.project.template.common.audit.AuditChain;
import com.project.template.common.audit.mapper.AuditLogMapper;
import com.project.template.config.properties.AppProperties;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.interceptor.DefaultTransactionAttribute;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;

@Configuration
@ConditionalOnProperty(name = "app.audit-archive.enabled", havingValue = "true")
class AuditArchiveJobConfig {

    static final String JOB_NAME = "auditArchiveJob";
    private static final String THROUGH_ID = "throughId";

    @Bean
    @ConditionalOnProperty(name = "app.audit-archive.store", havingValue = "directory", matchIfMissing = true)
    AuditArchiveStore auditArchiveStore(AppProperties properties, ObjectMapper mapper) throws IOException {
        String directory = properties.auditArchive().directory();
        if (!StringUtils.hasText(directory)) {
            throw new IllegalStateException("감사 로그 외부 보관을 켜려면 AUDIT_ARCHIVE_DIR을 지정하세요.");
        }
        return new DirectoryAuditArchiveStore(Path.of(directory), mapper);
    }

    @Bean
    Job auditArchiveJob(JobRepository repository, PlatformTransactionManager transactionManager,
                        AuditLogMapper mapper, AuditChain chain, AuditArchiveStore store,
                        AppProperties properties) {
        AuditArchiveExport export = new AuditArchiveExport(mapper, chain, store);
        var transaction = new DefaultTransactionAttribute();
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var step = new StepBuilder("auditArchiveStep", repository)
                .tasklet((contribution, context) -> {
                    var chunk = context.getStepContext();
                    Long throughId = (Long) chunk.getAttribute(THROUGH_ID);
                    if (throughId == null) {
                        throughId = mapper.latestId();
                        chunk.setAttribute(THROUGH_ID, throughId);
                    }
                    return export.exportNext(throughId, properties.auditArchive().rowsPerFile())
                            ? RepeatStatus.CONTINUABLE : RepeatStatus.FINISHED;
                }, transactionManager)
                .transactionAttribute(transaction)
                .build();
        return new JobBuilder(JOB_NAME, repository).start(step).build();
    }

    @Bean
    ManualBatchJob auditArchiveManualJob(Job auditArchiveJob) {
        return new ManualBatchJob() {
            @Override
            public String name() {
                return "audit-archive";
            }

            @Override
            public Job job() {
                return auditArchiveJob;
            }

            @Override
            public String label() {
                return "감사 로그 외부 보관";
            }

            @Override
            public String description() {
                return "마지막으로 보관한 행을 검증하고 신규 감사 로그를 JSONL로 내보냅니다.";
            }
        };
    }
}
