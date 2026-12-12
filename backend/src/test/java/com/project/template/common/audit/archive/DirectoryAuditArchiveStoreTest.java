package com.project.template.common.audit.archive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import com.project.template.common.audit.AuditChain;
import com.project.template.common.audit.AuditLogEntry;
import com.project.template.common.audit.archive.AuditArchiveStore.Range;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

class DirectoryAuditArchiveStoreTest {

    @TempDir
    Path directory;

    @Test
    void publishesOneRecordPerLineAndDoesNotOverwriteExistingData() throws Exception {
        var mapper = new JsonMapper();
        var store = new DirectoryAuditArchiveStore(directory, mapper);
        var range = new Range(1, 1, "a".repeat(64));
        var row = new AuditLogEntry(1L, LocalDateTime.of(2026, 12, 12, 10, 11), null, "tester",
                null, null, null, "TEST", null, null, null, null, "SUCCESS", null, "한 줄\n다음 줄",
                AuditChain.GENESIS, range.lastHash());
        Files.writeString(directory.resolve(".audit-interrupted.tmp"), "unfinished");
        assertThat(store.latest()).isEmpty();

        store.publish(range, List.of(row));
        store.publish(range, List.of(row));
        assertThatIOException().isThrownBy(() -> store.publish(range, List.of(row.withHash("b".repeat(64)))));

        try (var paths = Files.list(directory)) {
            Path archive = paths.filter(path -> path.toString().endsWith(".jsonl")).findFirst().orElseThrow();
            List<String> lines = Files.readAllLines(archive);
            assertThat(lines).hasSize(2);
            assertThat(mapper.readValue(lines.getLast(), AuditLogEntry.class)).isEqualTo(row);
        }
        assertThat(new DirectoryAuditArchiveStore(directory, mapper).latest()).contains(range);
    }
}
