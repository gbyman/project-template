package com.project.template.common.audit.archive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.project.template.common.audit.AuditChain;
import com.project.template.common.audit.AuditLogEntry;
import com.project.template.common.audit.archive.AuditArchiveStore.Range;
import com.project.template.common.audit.mapper.AuditLogMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AuditArchiveExportTest {

    private final AuditLogMapper mapper = mock(AuditLogMapper.class);
    private final AuditChain chain = mock(AuditChain.class);
    private final AuditArchiveStore store = mock(AuditArchiveStore.class);
    private final List<AuditLogEntry> rows = chainedRows(5);

    @Test
    void verifiesTheStoredCheckpointOncePerRunAndChainsFromWhatItPublished() throws Exception {
        AuditLogEntry archived = rows.getFirst();
        when(store.latest()).thenReturn(Optional.of(new Range(1, 1, archived.hash())));
        when(mapper.findById(1)).thenReturn(archived);
        when(chain.hash(any())).thenAnswer(call -> ((AuditLogEntry) call.getArgument(0)).hash());
        when(mapper.archiveRows(anyLong(), anyLong(), anyInt())).thenAnswer(call -> {
            long afterId = call.getArgument(0);
            long throughId = call.getArgument(1);
            int limit = call.getArgument(2);
            return rows.stream().filter(r -> r.id() > afterId && r.id() <= throughId).limit(limit).toList();
        });

        var run = new AuditArchiveExport(mapper, chain, store).start(5);
        int files = 1;
        while (run.exportNext(2)) {
            files++;
        }

        assertThat(files).isEqualTo(2);
        verify(store, times(1)).latest();
        verify(mapper, times(1)).findById(1);
        verify(store).publish(new Range(2, 3, rows.get(2).hash()), rows.subList(1, 3));
        verify(store).publish(new Range(4, 5, rows.get(4).hash()), rows.subList(3, 5));
    }

    private static List<AuditLogEntry> chainedRows(int count) {
        List<AuditLogEntry> result = new ArrayList<>();
        String previous = AuditChain.GENESIS;
        for (long id = 1; id <= count; id++) {
            String hash = "%064x".formatted(id);
            result.add(new AuditLogEntry(id, LocalDateTime.of(2026, 12, 1, 0, 0), null, "archive-test", null, null,
                    null, "TEST_ARCHIVE", null, null, null, null, "SUCCESS", null, "row " + id, previous, hash));
            previous = hash;
        }
        return result;
    }
}
