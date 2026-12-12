package com.project.template.common.audit.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.project.template.common.audit.AuditLogEntry;
import com.project.template.common.audit.dto.AuditLogDtos.AuditLogQuery;
import com.project.template.common.audit.dto.AuditLogDtos.AuditLogRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.cursor.Cursor;

/**
 * audit_log (추가 전용) - 엔티티 변경 감지로 수정될 여지가 없도록 JPA 엔티티 대신 MyBatis 로만 다룬다.
 * SQL: resources/mapper/audit/AuditLogMapper.xml
 */
@Mapper
public interface AuditLogMapper {

    /** 체인 쓰기 직렬화 (트랜잭션 advisory lock, 커밋·롤백 시 해제) */
    int lockChain();

    /** 마지막 행의 hash (없으면 null) */
    String lastHash();

    void insert(AuditLogEntry entry);

    /** 검색 (최신순) */
    List<AuditLogRow> search(@Param("q") AuditLogQuery query, @Param("offset") long offset, @Param("limit") int limit);

    long count(@Param("q") AuditLogQuery query);

    /** 기간 안 첫·마지막 행 id (행이 없으면 null) */
    IdRange idRange(@Param("from") LocalDateTime from, @Param("toExclusive") LocalDateTime toExclusive);

    IdRange allIdRange();

    long latestId();

    AuditLogEntry findById(@Param("id") long id);

    List<AuditLogEntry> archiveRows(@Param("afterId") long afterId, @Param("throughId") long throughId,
                                    @Param("limit") int limit);

    /** id 바로 앞 행의 hash (없으면 null) */
    String hashBefore(@Param("id") long id);

    /** [fromId, toId] 행을 id 순으로 (무결성 확인) */
    Cursor<AuditLogEntry> streamRange(@Param("fromId") long fromId, @Param("toId") long toId);

    record IdRange(Long minId, Long maxId) {
    }
}
