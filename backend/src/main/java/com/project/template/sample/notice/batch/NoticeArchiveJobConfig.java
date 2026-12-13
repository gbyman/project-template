package com.project.template.sample.notice.batch;

import java.time.LocalDateTime;

import javax.sql.DataSource;

import com.project.template.common.logging.MdcTaskDecorator;
import com.project.template.common.util.DateTimeUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.ItemProcessor;
import org.springframework.batch.infrastructure.item.database.JdbcBatchItemWriter;
import org.springframework.batch.infrastructure.item.database.JdbcCursorItemReader;
import org.springframework.batch.infrastructure.item.database.builder.JdbcBatchItemWriterBuilder;
import org.springframework.batch.infrastructure.item.database.builder.JdbcCursorItemReaderBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * [샘플 배치] 보관기간이 지난 공지사항을 archived 처리.
 *
 * <pre>
 * Reader    : JdbcCursorItemReader  - 대상 조회 (cursor 스트리밍)
 * Processor : 상단고정(pinned) 공지는 제외 (null 반환 = skip)
 * Writer    : JdbcBatchItemWriter   - UPDATE 일괄 실행 (JDBC batch)
 * </pre>
 *
 * <h3>Spring Batch 6 변경점 (5.x 에서 넘어올 때 주의)</h3>
 * <ul>
 *   <li>패키지 이동: Job/Step → core.job / core.step, ItemReader/Writer → batch.infrastructure.item</li>
 *   <li>{@code chunk(size)} 가 새 ChunkOrientedStep 을 생성하며 transactionManager 는 별도 메서드로 지정</li>
 *   <li>{@code taskExecutor(...)} 로 청크 내 아이템을 병렬 처리 (여기서는 virtual thread)</li>
 *   <li>JobLauncher 대신 JobOperator 사용 ({@link BatchJobRunner})</li>
 * </ul>
 */
@Slf4j
@Configuration
public class NoticeArchiveJobConfig {

    public static final String JOB_NAME = "noticeArchiveJob";
    private static final String STEP_NAME = "noticeArchiveStep";

    public record NoticeArchiveItem(Long id, String title, boolean pinned, LocalDateTime createdAt) {
    }

    @Bean
    public Job noticeArchiveJob(JobRepository jobRepository, Step noticeArchiveStep) {
        return new JobBuilder(JOB_NAME, jobRepository)
                .start(noticeArchiveStep)
                .build();
    }

    @Bean
    public Step noticeArchiveStep(JobRepository jobRepository,
                                  PlatformTransactionManager transactionManager,
                                  JdbcCursorItemReader<NoticeArchiveItem> noticeArchiveReader,
                                  JdbcBatchItemWriter<NoticeArchiveItem> noticeArchiveWriter,
                                  NoticeArchiveProperties props) {
        return new StepBuilder(STEP_NAME, jobRepository)
                .<NoticeArchiveItem, NoticeArchiveItem>chunk(props.chunkSize())
                .reader(noticeArchiveReader)
                .processor(noticeArchiveProcessor())
                .writer(noticeArchiveWriter)
                .transactionManager(transactionManager)
                .taskExecutor(batchItemExecutor(props.concurrency()))
                .build();
    }

    /**
     * 반환 타입을 구현 클래스(JdbcCursorItemReader)로 선언해야 step scope proxy 가 ItemStream 을 구현해
     * open/close 가 호출된다. (ItemReader 로 선언하면 "Reader must be open" 오류)
     */
    @Bean
    @StepScope
    public JdbcCursorItemReader<NoticeArchiveItem> noticeArchiveReader(
            DataSource dataSource,
            @Value("#{jobParameters['retentionDays']}") Long retentionDays) {
        LocalDateTime cutoff = DateTimeUtils.now().minusDays(retentionDays == null ? 365 : retentionDays);
        log.info("[Batch] {} cutoff={}", JOB_NAME, cutoff);
        return new JdbcCursorItemReaderBuilder<NoticeArchiveItem>()
                .name("noticeArchiveReader")
                .dataSource(dataSource)
                .sql("""
                        SELECT id, title, pinned, created_at
                          FROM notice
                         WHERE archived = false
                           AND created_at < ?
                         ORDER BY id
                        """)
                .queryArguments(cutoff)
                .fetchSize(500)
                .dataRowMapper(NoticeArchiveItem.class)
                .build();
    }

    @Bean
    public JdbcBatchItemWriter<NoticeArchiveItem> noticeArchiveWriter(DataSource dataSource) {
        return new JdbcBatchItemWriterBuilder<NoticeArchiveItem>()
                .dataSource(dataSource)
                .sql("""
                        UPDATE notice
                           SET archived = true, archived_at = ?, updated_at = ?, updated_by = 'batch'
                         WHERE id = ?
                        """)
                // 시각은 앱 시계(KST)로 - DB now() 는 서버 시간대(MySQL 은 보통 UTC)를 따른다
                .itemPreparedStatementSetter((item, ps) -> {
                    LocalDateTime now = DateTimeUtils.now();
                    ps.setObject(1, now);
                    ps.setObject(2, now);
                    ps.setLong(3, item.id());
                })
                .build();
    }

    private ItemProcessor<NoticeArchiveItem, NoticeArchiveItem> noticeArchiveProcessor() {
        // 아이템 처리는 virtual thread 에서 병렬 실행되므로 processor 는 상태를 갖지 않아야 한다(thread-safe)
        return item -> item.pinned() ? null : item;
    }

    private SimpleAsyncTaskExecutor batchItemExecutor(int concurrency) {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("vt-batch-");
        executor.setVirtualThreads(true);
        executor.setConcurrencyLimit(concurrency);
        executor.setTaskDecorator(new MdcTaskDecorator());
        return executor;
    }
}
