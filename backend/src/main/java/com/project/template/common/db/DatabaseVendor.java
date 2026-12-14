package com.project.template.common.db;

/**
 * 지원하는 DB 종류. DB 별로 SQL 이 갈리는 곳(MyBatis {@code databaseId}, 배치 실행 잠금)은 이 판별 하나를 쓴다.
 *
 * <p>잠금 동작 요약 (DB 별 SQL 이 다른 곳):
 * <ul>
 *   <li>감사 로그 체인(AuditLogMapper.lockChain): PostgreSQL 은 트랜잭션 advisory lock, MySQL 은
 *       {@code audit_chain_guard} 행 {@code FOR UPDATE}. 둘 다 트랜잭션이 끝나면 풀린다.</li>
 *   <li>배치 실행 등록(BatchLaunchLock): PostgreSQL 은 트랜잭션 advisory lock(rollback 으로 해제),
 *       MySQL 은 세션 잠금 {@code GET_LOCK}(직접 {@code RELEASE_LOCK}, 실패하면 연결을 버린다).</li>
 * </ul>
 */
public enum DatabaseVendor {
    POSTGRESQL("PostgreSQL"),
    MYSQL("MySQL"),
    ORACLE("Oracle");

    private final String productName;

    DatabaseVendor(String productName) {
        this.productName = productName;
    }

    /** JDBC {@code DatabaseMetaData#getDatabaseProductName()} 값. MyBatis {@code databaseId} 로도 쓴다 */
    public String productName() {
        return productName;
    }

    public static DatabaseVendor of(String productName) {
        for (DatabaseVendor vendor : values()) {
            if (vendor.productName.equals(productName)) {
                return vendor;
            }
        }
        throw new IllegalStateException("지원하지 않는 DB 입니다: " + productName + " (PostgreSQL, MySQL, Oracle)");
    }
}
