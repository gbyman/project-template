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

    /**
     * 배치 실행 하나를 시작한다. 외부 보관의 마지막 파일과 DB 의 해당 행은 여기서 한 번만 검증하고,
     * 이후 파일은 이 실행이 직접 검증·게시한 범위를 체크포인트로 이어 쓴다.
     * 실행 도중 누가 보관 파일이나 체크포인트 행을 바꾸면 그 실행에서는 알아채지 못하고, 다음 실행의 시작 검증이 잡는다.
     * (새로 내보내는 행은 파일마다 HMAC 체인을 검증하므로, 실행 중 DB 변경은 체인 불일치로 실패한다.)
     */
    Run start(long throughId) throws IOException {
        Range checkpoint = store.latest().orElse(null);
        if (checkpoint != null) {
            verifyCheckpoint(checkpoint);
        }
        return new Run(throughId, checkpoint);
    }

    private void verifyCheckpoint(Range checkpoint) {
        AuditLogEntry saved = mapper.findById(checkpoint.lastId());
        if (saved == null || !checkpoint.lastHash().equals(saved.hash()) || !chain.hash(saved).equals(saved.hash())) {
            throw new IllegalStateException("외부 보관의 마지막 감사 로그 행이 DB에 없거나 변경됐습니다 (id="
                    + checkpoint.lastId() + ")");
        }
    }

    /** 시작 시점에 읽은 마지막 id 까지 진행하는 한 번의 실행 */
    final class Run {

        private final long throughId;
        private Range checkpoint;

        private Run(long throughId, Range checkpoint) {
            this.throughId = throughId;
            this.checkpoint = checkpoint;
        }

        /** Spring Batch 트랜잭션마다 한 파일씩 게시한다. 더 보낼 행이 남았으면 true */
        boolean exportNext(int rowsPerFile) throws IOException {
            long afterId = checkpoint == null ? 0 : checkpoint.lastId();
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
            Range published = new Range(first.id(), last.id(), last.hash());
            store.publish(published, rows);
            checkpoint = published;
            log.info("[Audit archive] published firstId={} lastId={} rows={}", first.id(), last.id(), rows.size());
            return last.id() < throughId;
        }
    }
}
