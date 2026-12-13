package com.project.template.common.audit.archive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
        var chain = mock(AuditChain.class);
        var store = new DirectoryAuditArchiveStore(directory, mapper, chain);
        var range = new Range(1, 1, "a".repeat(64));
        var row = row(1, AuditChain.GENESIS, range.lastHash());
        when(chain.hash(row)).thenReturn(row.hash());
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
        assertThat(new DirectoryAuditArchiveStore(directory, mapper, chain).latest()).contains(range);
    }

    @Test
    void detectsAMissingInteriorRowInAFileWithNonconsecutiveIds() throws Exception {
        var chain = mock(AuditChain.class);
        var first = row(1, AuditChain.GENESIS, "a".repeat(64));
        var middle = row(3, first.hash(), "b".repeat(64));
        var last = row(6, middle.hash(), "c".repeat(64));
        for (var entry : List.of(first, middle, last)) {
            when(chain.hash(entry)).thenReturn(entry.hash());
        }
        var store = new DirectoryAuditArchiveStore(directory, new JsonMapper(), chain);
        var range = new Range(first.id(), last.id(), last.hash());
        store.publish(range, List.of(first, middle, last));
        assertThat(store.latest()).contains(range);

        Path archive;
        try (var paths = Files.list(directory)) {
            archive = paths.findFirst().orElseThrow();
        }
        var lines = Files.readAllLines(archive);
        Files.write(archive, List.of(lines.getFirst(), lines.get(1), lines.getLast()));

        assertThatIOException().isThrownBy(store::latest).withMessageContaining("HMAC 체인");
    }

    private static AuditLogEntry row(long id, String previousHash, String hash) {
        return new AuditLogEntry(id, LocalDateTime.of(2026, 12, 12, 10, 11), null, "tester",
                null, null, null, "TEST", null, null, null, null, "SUCCESS", null, "한 줄\n다음 줄", previousHash, hash);
    }

    /** 하드 링크를 못 만드는 저장소(SMB·일부 NAS)에서도 게시하고, 이미 있는 다른 내용은 덮어쓰지 않는다 */
    @Test
    void publishesWhereHardLinksAreUnsupported() throws Exception {
        var chain = mock(AuditChain.class);
        var store = new DirectoryAuditArchiveStore(directory, new JsonMapper(), chain, (target, existing) -> {
            throw new UnsupportedOperationException("no hard links");
        });
        var range = new Range(1, 1, "a".repeat(64));
        var row = row(1, AuditChain.GENESIS, range.lastHash());
        when(chain.hash(row)).thenReturn(row.hash());

        store.publish(range, List.of(row));
        store.publish(range, List.of(row));
        assertThatIOException().isThrownBy(() -> store.publish(range, List.of(row.withHash("b".repeat(64)))));

        assertThat(store.latest()).contains(range);
        try (var paths = Files.list(directory)) {
            assertThat(paths.map(p -> p.getFileName().toString())).noneMatch(n -> n.endsWith(".tmp"));
        }
    }
}
