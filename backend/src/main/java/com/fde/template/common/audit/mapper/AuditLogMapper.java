package com.fde.template.common.audit.mapper;

import com.fde.template.common.audit.AuditLogEntry;
import org.apache.ibatis.annotations.Mapper;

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
}
