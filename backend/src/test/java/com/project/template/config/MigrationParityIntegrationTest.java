package com.project.template.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.JdbcDatabaseContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * PostgreSQL(db/migration)과 MySQL(db/mysql/migration) 마이그레이션은 따로 쓰므로, 끝난 스키마의 테이블·컬럼이 같은지 확인한다.
 * 한쪽에만 새 V 파일을 추가하면 여기서 실패한다. (./gradlew mysqlTest - 두 DB 를 모두 띄운다)
 */
@Tag("integration")
@EnabledIfSystemProperty(named = "test.mysql", matches = "true")
class MigrationParityIntegrationTest {

    /** DB 기능 차이로 한쪽에만 있는 테이블: MySQL 은 시퀀스 대신 *_SEQ 테이블, 감사 체인 잠금용 행 */
    private static final Set<String> MYSQL_ONLY = Set.of(
            "audit_chain_guard", "batch_job_execution_seq", "batch_step_execution_seq",
            "batch_job_instance_seq");

    @Test
    void bothVendorsEndWithTheSameTablesAndColumns() {
        try (var postgres = new PostgreSQLContainer("postgres:17-alpine");
             var mysql = new MySQLContainer("mysql:8.4").withCommand("--log-bin-trust-function-creators=ON")) {
            postgres.start();
            mysql.start();

            Map<String, Set<String>> pg = columns(migrate(postgres, "db/migration"),
                    "SELECT table_name, column_name FROM information_schema.columns WHERE table_schema = 'public'");
            Map<String, Set<String>> my = columns(migrate(mysql, "db/mysql/migration"),
                    "SELECT table_name, column_name FROM information_schema.columns WHERE table_schema = DATABASE()");
            MYSQL_ONLY.forEach(my::remove);

            assertThat(pg).containsKeys("users", "audit_log", "batch_job_execution");
            assertThat(my).isEqualTo(pg);
        }
    }

    private static DataSource migrate(JdbcDatabaseContainer<?> db, String location) {
        DataSource dataSource = new DriverManagerDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:" + location).load().migrate();
        return dataSource;
    }

    private static Map<String, Set<String>> columns(DataSource dataSource, String sql) {
        Map<String, Set<String>> tables = new TreeMap<>();
        new JdbcTemplate(dataSource).query(sql, rs -> {
            String table = rs.getString(1).toLowerCase();
            if (!table.equals("flyway_schema_history")) {
                tables.computeIfAbsent(table, t -> new TreeSet<>()).add(rs.getString(2).toLowerCase());
            }
        });
        return tables;
    }
}
