package com.project.template.batch;

import com.project.template.common.db.DatabaseVendor;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import lombok.extern.slf4j.Slf4j;

/** 같은 Job 이름의 실행 등록을 직렬화하는 DB 잠금 (동작 요약은 {@link DatabaseVendor}) */
@Slf4j
enum BatchLaunchLock {
    /** 트랜잭션 advisory lock - 등록 트랜잭션을 rollback 하면 풀린다 */
    POSTGRESQL("SELECT pg_try_advisory_xact_lock(hashtextextended(?, 0))", null),
    /** 세션 잠금 - 직접 풀어야 하고, 못 풀면 연결째 버려야 다음 등록이 막히지 않는다 */
    MYSQL("SELECT GET_LOCK(SHA2(CONCAT(DATABASE(), ':', ?), 256), 0)",
            "SELECT RELEASE_LOCK(SHA2(CONCAT(DATABASE(), ':', ?), 256))"),
    ORACLE(null, null);

    private final String acquireSql;
    private final String releaseSql;

    BatchLaunchLock(String acquireSql, String releaseSql) {
        this.acquireSql = acquireSql;
        this.releaseSql = releaseSql;
    }

    static BatchLaunchLock of(DatabaseVendor vendor) {
        return switch (vendor) {
            case POSTGRESQL -> POSTGRESQL;
            case MYSQL -> MYSQL;
            case ORACLE -> ORACLE;
        };
    }

    boolean tryAcquire(Connection connection, String jobName) throws SQLException {
        if (this == ORACLE) {
            return tryOracleLaunchLock(connection, jobName);
        }
        return query(connection, acquireSql, jobName);
    }

    /** @return 해제했거나 해제가 필요 없으면 true. false 면 잠금이 연결에 남았을 수 있다 */
    boolean release(Connection connection, String jobName) {
        if (releaseSql == null) {
            return true;
        }
        try {
            query(connection, releaseSql, jobName);
            return true;
        } catch (SQLException e) {
            log.warn("[Batch] launch lock release failed job={}: {}", jobName, e.toString());
            return false;
        }
    }

    private static boolean tryOracleLaunchLock(Connection connection, String jobName) throws SQLException {
        try (PreparedStatement lock = connection.prepareStatement(
                "SELECT job_name FROM batch_launch_guard WHERE job_name = ? FOR UPDATE NOWAIT")) {
            lock.setString(1, jobName);
            try (ResultSet row = lock.executeQuery()) {
                if (row.next()) {
                    return true;
                }
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO batch_launch_guard(job_name) VALUES (?)")) {
                insert.setString(1, jobName);
                insert.executeUpdate();
            } catch (SQLException duplicate) {
                if (duplicate.getErrorCode() != 1) {
                    throw duplicate;
                }
            }
            connection.commit();
            try (ResultSet row = lock.executeQuery()) {
                if (!row.next()) {
                    throw new SQLException("Missing batch launch guard for " + jobName);
                }
                return true;
            }
        } catch (SQLException failure) {
            if (failure.getErrorCode() == 54) {
                return false;
            }
            throw failure;
        }
    }

    private static boolean query(Connection connection, String sql, String jobName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, "batch-job:" + jobName);
            try (ResultSet result = statement.executeQuery()) {
                result.next();
                return result.getBoolean(1);
            }
        }
    }
}
