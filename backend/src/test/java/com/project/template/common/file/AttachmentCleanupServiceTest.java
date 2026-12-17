package com.project.template.common.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

class AttachmentCleanupServiceTest {

    @Test
    void commitsDeletionStatusBeforeDeletingFilesAndRemovesRowsAfterward() {
        List<String> events = new ArrayList<>();
        AttachmentRepository repository = mock(AttachmentRepository.class);
        Attachment orphan = mock(Attachment.class);
        when(orphan.getId()).thenReturn(1L);
        when(orphan.getStorageKey()).thenReturn("k1");
        Attachment confirmed = mock(Attachment.class);
        when(confirmed.getId()).thenReturn(2L);
        when(repository.findCleanupCandidates(eq(0L), any(), eq(AttachmentStatus.TEMP),
                eq(AttachmentStatus.DELETE_PENDING), any(Pageable.class)))
                .thenReturn(List.of(orphan, confirmed));
        when(repository.markForDeletionIfExpired(eq(1L), any(), eq(AttachmentStatus.TEMP), eq(AttachmentStatus.DELETE_PENDING)))
                .thenAnswer(invocation -> {
                    events.add("rows-marked");
                    return 1;
                });
        when(repository.deletePending(List.of(1L), AttachmentStatus.DELETE_PENDING)).thenAnswer(invocation -> {
            events.add("rows-deleted");
            return 1;
        });
        FileStorage storage = mock(FileStorage.class);
        doAnswer(inv -> events.add("file-deleted:" + inv.getArgument(0))).when(storage).delete(anyString());

        AttachmentCleanupService service = new AttachmentCleanupService(repository, storage, new RecordingTxManager(events));

        assertThat(service.cleanupOrphans(Duration.ofHours(24))).isEqualTo(1);
        assertThat(events).containsExactly("begin", "rows-marked", "commit", "file-deleted:k1", "begin", "rows-deleted", "commit");
    }

    private static final class RecordingTxManager extends AbstractPlatformTransactionManager {
        private final List<String> events;

        RecordingTxManager(List<String> events) {
            this.events = events;
        }

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, org.springframework.transaction.TransactionDefinition definition) {
            events.add("begin");
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            events.add("commit");
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            events.add("rollback");
        }
    }
}
