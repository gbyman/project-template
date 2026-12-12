package com.project.template.common.audit.archive;

import java.io.IOException;
import java.util.List;

import com.project.template.common.audit.AuditChain;
import com.project.template.common.audit.AuditLogEntry;
import com.project.template.common.audit.archive.AuditArchiveStore.Range;
import com.project.template.common.audit.mapper.AuditLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@RequiredArgsConstructor
class AuditArchiveExport {

    private final AuditLogMapper mapper;
    private final AuditChain chain;
    private final AuditArchiveStore store;

    /** Spring Batch 트랜잭션마다 한 파일씩 게시하고, 시작 시점에 읽은 마지막 id까지 진행한다. */
    boolean exportNext(long throughId, int rowsPerFile) throws IOException {
        Range checkpoint = store.latest().orElse(null);
        long afterId = checkpoint == null ? 0 : checkpoint.lastId();
        if (checkpoint != null) {
            verifyCheckpoint(checkpoint);
        }
        if (afterId >= throughId) {
            return false;
        }

        List<AuditLogEntry> rows = mapper.archiveRows(afterId, throughId, rowsPerFile);
        if (rows.isEmpty() || (rows.size() < rowsPerFile && rows.getLast().id() < throughId)) {
            throw new IllegalStateException("감사 로그 내보내기 대상 마지막 행이 없습니다 (id=" + throughId + ")");
        }
        AuditLogEntry first = rows.getFirst();
        String expectedPrevious = checkpoint == null ? first.prevHash() : checkpoint.lastHash();
        if (checkpoint == null && !AuditChain.GENESIS.equals(expectedPrevious)) {
            log.warn("[Audit archive] first retained row is not the genesis row id={}", first.id());
        }
        for (AuditLogEntry row : rows) {
            if (!expectedPrevious.equals(row.prevHash()) || !chain.hash(row).equals(row.hash())) {
                throw new IllegalStateException("감사 로그 HMAC 체인이 일치하지 않습니다 (id=" + row.id() + ")");
            }
            expectedPrevious = row.hash();
        }

        AuditLogEntry last = rows.getLast();
        store.publish(new Range(first.id(), last.id(), last.hash()), rows);
        log.info("[Audit archive] published firstId={} lastId={} rows={}", first.id(), last.id(), rows.size());
        return last.id() < throughId;
    }

    private void verifyCheckpoint(Range checkpoint) {
        AuditLogEntry saved = mapper.findById(checkpoint.lastId());
        if (saved == null || !checkpoint.lastHash().equals(saved.hash()) || !chain.hash(saved).equals(saved.hash())) {
            throw new IllegalStateException("외부 보관의 마지막 감사 로그 행이 DB에 없거나 변경됐습니다 (id="
                    + checkpoint.lastId() + ")");
        }
    }
}
