package com.project.template.common.audit.archive;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.project.template.IntegrationTestBase;
import com.project.template.batch.BatchJobRunner;
import com.project.template.batch.ManualBatchJobRegistry;
import com.project.template.common.audit.AuditEvent;
import com.project.template.common.audit.AuditLogEntry;
import com.project.template.common.audit.AuditLogWriter;
import com.project.template.common.audit.AuditResult;
import com.project.template.common.audit.archive.AuditArchiveStore.Range;
import com.project.template.common.audit.mapper.AuditLogMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

class AuditArchiveIntegrationTest extends IntegrationTestBase {

    @TempDir
    static Path directory;

    @DynamicPropertySource
    static void archiveSettings(DynamicPropertyRegistry properties) {
        properties.add("app.audit-archive.enabled", () -> true);
        properties.add("app.audit-archive.directory", () -> directory.toString());
        properties.add("app.audit-archive.rows-per-file", () -> 2);
    }

    @Autowired AuditLogWriter writer;
    @Autowired AuditLogMapper logs;
    @Autowired ManualBatchJobRegistry jobs;
    @Autowired BatchJobRunner runner;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transaction;
    @Autowired ObjectMapper json;

    @BeforeEach
    void clearArchiveFiles() throws IOException {
        for (Path file : files()) {
            Files.delete(file);
        }
    }

    @Test
    void stopsWhenCheckpointBodyIsMissingOrChangedAndResumesAfterRecovery() throws IOException {
        write("보관된 기록");
        assertThat(run()).isEqualTo("COMPLETED");
        List<Path> published = files();
        Path checkpoint = published.getLast();
        List<String> intact = Files.readAllLines(checkpoint);
        write("다음 보관 대상");

        Files.write(checkpoint, List.of(intact.getFirst()));
        assertThat(run()).as("헤더만 남은 보관 파일").isEqualTo("FAILED");
        assertThat(files()).isEqualTo(published);

        var changed = new ArrayList<>(intact);
        changed.set(changed.size() - 1, intact.getLast().replace("TEST_ARCHIVE", "CHANGED_ARCHIVE"));
        assertThat(changed).isNotEqualTo(intact);
        Files.write(checkpoint, changed);
        assertThat(run()).as("본문이 변경된 보관 파일").isEqualTo("FAILED");
        assertThat(files()).isEqualTo(published);

        Files.write(checkpoint, intact);
        assertThat(run()).isEqualTo("COMPLETED");
        assertThat(files()).containsAll(published).hasSize(published.size() + 1);
        assertThat(Files.readAllLines(checkpoint)).isEqualTo(intact);
    }

    @Test
    void archivesInOrderAndDetectsChangedOrDeletedCheckpoint() throws IOException {
        write("첫 기록");
        write("두 번째 기록");
        write("세 번째 기록");
        long initialLastId = logs.latestId();

        assertThat(run()).isEqualTo("COMPLETED");
        List<Path> initialFiles = files();
        assertThat(initialFiles.size()).isGreaterThanOrEqualTo(2);
        List<AuditLogEntry> restored = new ArrayList<>();
        for (Path file : initialFiles) {
            List<String> lines = Files.readAllLines(file);
            assertThat(lines.size()).isBetween(2, 3);
            Range range = json.readValue(lines.getFirst(), Range.class);
            List<AuditLogEntry> entries = lines.subList(1, lines.size()).stream()
                    .map(line -> json.readValue(line, AuditLogEntry.class)).toList();
            assertThat(entries.getFirst().id()).isEqualTo(range.firstId());
            assertThat(entries.getLast().id()).isEqualTo(range.lastId());
            assertThat(entries.getLast().hash()).isEqualTo(range.lastHash());
            restored.addAll(entries);
        }
        assertThat(restored).containsExactlyElementsOf(logs.archiveRows(0, initialLastId, restored.size() + 1));

        assertThat(run()).isEqualTo("COMPLETED");
        assertThat(files()).isEqualTo(initialFiles);

        write("새 기록");
        long lastId = logs.latestId();
        assertThat(run()).isEqualTo("COMPLETED");
        List<Path> nextFiles = files();
        assertThat(nextFiles).hasSize(initialFiles.size() + 1).containsAll(initialFiles);
        List<String> nextFile = Files.readAllLines(nextFiles.getLast());
        AuditLogEntry last = logs.findById(lastId);
        assertThat(json.readValue(nextFile.getFirst(), Range.class)).isEqualTo(new Range(lastId, lastId, last.hash()));
        assertThat(json.readValue(nextFile.getLast(), AuditLogEntry.class)).isEqualTo(last);

        mutateAuditLog("UPDATE audit_log SET detail = ? WHERE id = ?", "변경된 기록", lastId);
        try {
            assertThat(run()).isEqualTo("FAILED");
            assertThat(files()).isEqualTo(nextFiles);
        } finally {
            mutateAuditLog("UPDATE audit_log SET detail = ? WHERE id = ?", last.detail(), lastId);
        }
        // 이 테스트에서 추가한 끝 행만 삭제한다. 이전 행들의 체인은 그대로 유효하다.
        mutateAuditLog("DELETE FROM audit_log WHERE id = ?", lastId);
        assertThat(run()).isEqualTo("FAILED");
        assertThat(files()).isEqualTo(nextFiles);
    }

    private void write(String detail) {
        writer.write(new AuditEvent(null, "archive-test", null, null, null, "TEST_ARCHIVE", null,
                null, null, null, AuditResult.SUCCESS, null, detail));
    }

    private List<Path> files() throws IOException {
        try (var paths = Files.list(directory)) {
            return paths.sorted().toList();
        }
    }

    private String run() {
        return runner.run(jobs.get("audit-archive").job(), new JobParametersBuilder()).status();
    }

    private void mutateAuditLog(String sql, Object... parameters) {
        transaction.executeWithoutResult(status -> {
            jdbc.execute("ALTER TABLE audit_log DISABLE TRIGGER USER");
            jdbc.update(sql, parameters);
            jdbc.execute("ALTER TABLE audit_log ENABLE TRIGGER USER");
        });
    }
}
