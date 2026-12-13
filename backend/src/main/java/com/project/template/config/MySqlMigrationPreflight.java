package com.project.template.config;

import com.project.template.common.db.DatabaseVendor;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.springframework.stereotype.Component;

/**
 * MySQL 마이그레이션 전 확인: 감사 로그 append-only 트리거(V6)를 만들 수 있는가.
 *
 * <p>binlog 가 켜진 MySQL(8.x 기본값)에서는 SUPER 권한이나 {@code log_bin_trust_function_creators=ON} 이 없으면
 * {@code CREATE TRIGGER} 가 실패한다(ERROR 1419). MySQL DDL 은 rollback 되지 않아 V6 의 테이블만 만들어진 채 멈추므로,
 * 시작하기 전에 이유를 밝혀 실패한다. 설정 방법은 docs/DEPLOY.md.
 */
@Component
class MySqlMigrationPreflight implements Callback {

    @Override
    public boolean supports(Event event, Context context) {
        return event == Event.BEFORE_MIGRATE;
    }

    @Override
    public boolean canHandleInTransaction(Event event, Context context) {
        return true;
    }

    @Override
    public void handle(Event event, Context context) {
        try {
            Connection connection = context.getConnection();
            if (DatabaseVendor.of(connection.getMetaData().getDatabaseProductName()) != DatabaseVendor.MYSQL) {
                return;
            }
            problem(exists(connection, """
                            SELECT COUNT(*) FROM information_schema.TRIGGERS
                             WHERE TRIGGER_SCHEMA = DATABASE() AND TRIGGER_NAME = 'audit_log_no_update'"""),
                    exists(connection, "SELECT @@log_bin"),
                    exists(connection, "SELECT @@log_bin_trust_function_creators"),
                    exists(connection, """
                            SELECT COUNT(*) FROM information_schema.USER_PRIVILEGES
                             WHERE PRIVILEGE_TYPE = 'SUPER'
                               AND GRANTEE = CONCAT('''', SUBSTRING_INDEX(CURRENT_USER(), '@', 1), '''@''',
                                                    SUBSTRING_INDEX(CURRENT_USER(), '@', -1), '''')"""))
                    .ifPresent(message -> {
                        throw new FlywayException(message);
                    });
        } catch (SQLException e) {
            throw new FlywayException("MySQL 마이그레이션 사전 확인 실패", e);
        }
    }

    static Optional<String> problem(boolean triggerExists, boolean binlogOn, boolean trustCreators, boolean hasSuper) {
        if (triggerExists || !binlogOn || trustCreators || hasSuper) {
            return Optional.empty();
        }
        return Optional.of("binlog 가 켜진 MySQL 에서는 감사 로그 트리거를 만들 수 없습니다. "
                + "서버에 log_bin_trust_function_creators=ON 을 설정하거나 마이그레이션 계정에 SUPER 권한을 주세요 (docs/DEPLOY.md)");
    }

    private static boolean exists(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            return result.next() && result.getLong(1) > 0;
        }
    }

    @Override
    public String getCallbackName() {
        return "mysql-preflight";
    }
}
