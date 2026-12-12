package com.project.template.common.audit.archive;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import com.project.template.common.audit.AuditLogEntry;

/** DB와 독립된 저장소. 게시가 성공한 범위만 다음 실행의 기준으로 삼는다. */
public interface AuditArchiveStore {

    Optional<Range> latest() throws IOException;

    /** 범위와 행을 한 번에 게시한다. 같은 내용의 재시도는 성공으로 처리하고 다른 내용으로 덮어쓰지 않는다. */
    void publish(Range range, List<AuditLogEntry> rows) throws IOException;

    record Range(long firstId, long lastId, String lastHash) {
        public Range {
            if (firstId < 1 || lastId < firstId || lastHash == null || !lastHash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("감사 로그 보관 범위가 올바르지 않습니다.");
            }
        }
    }
}
