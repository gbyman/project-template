package com.project.template.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.mysql.cj.conf.PropertyKey;
import com.mysql.cj.jdbc.JdbcConnection;
import com.project.template.IntegrationTestBase;
import com.project.template.user.User;
import com.project.template.user.UserRepository;
import com.project.template.user.UserRole;
import java.sql.Connection;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * PostgreSQL 과 MySQL 이 같은 의미로 동작해야 하는 DB 성질 (./gradlew test 와 ./gradlew mysqlTest 양쪽에서 실행).
 * MySQL 컨테이너는 서버 기본 collation(utf8mb4_0900_ai_ci)으로 띄우므로, 스키마가 collation 을 직접 정해야 통과한다.
 */
class DatabaseBehaviorIntegrationTest extends IntegrationTestBase {

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    UserRepository userRepository;

    @Autowired
    DataSource dataSource;

    @Test
    void loginIdLookupIsCaseSensitive() {
        String loginId = uniqueId("case-");
        userRepository.saveAndFlush(new User(loginId, "x", "테스트", null, UserRole.USER));

        assertThat(userRepository.findByLoginId(loginId)).isPresent();
        assertThat(userRepository.findByLoginId(loginId.toUpperCase())).isEmpty();
    }

    @Test
    void storageKeysDifferingInCaseOrAccentAreDistinct() {
        String key = uniqueId("key-");
        for (String k : new String[] {key + "e", key.toUpperCase() + "E", key + "é"}) {
            jdbcTemplate.update("""
                    INSERT INTO attachment (status, original_name, storage_key, content_type, size_bytes, created_at, created_by, updated_at, updated_by)
                    VALUES ('TEMP', 'a.txt', ?, 'text/plain', 1, CURRENT_TIMESTAMP, 'test', CURRENT_TIMESTAMP, 'test')""", k);
        }
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM attachment WHERE storage_key = ?", Integer.class, key + "e"))
                .isEqualTo(1);
    }

    /** DB_URL 을 바꿔도(운영) fetchSize 스트리밍이 동작해야 한다 - URL 이 아니라 연결 속성으로 켠다 */
    @Test
    @EnabledIfSystemProperty(named = "test.mysql", matches = "true")
    void mysqlUsesCursorFetchRegardlessOfUrl() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            boolean cursorFetch = connection.unwrap(JdbcConnection.class).getPropertySet()
                    .getBooleanProperty(PropertyKey.useCursorFetch).getValue();
            assertThat(cursorFetch).isTrue();
        }
    }
}
