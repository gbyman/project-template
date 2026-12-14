package com.project.template;

import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.JdbcDatabaseContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.oracle.OracleContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * 통합 테스트 베이스 - Testcontainers 로 실제 PostgreSQL 기동 (Docker 필요).
 * Docker 가 없는 환경: ./gradlew test -PexcludeIntegration
 *
 * <p>싱글턴 컨테이너: JVM 당 한 번만 띄우고 모든 테스트 클래스가 공유한다 (종료 시 Ryuk 가 정리).
 * {@code @Testcontainers/@Container} 를 쓰면 클래스마다 컨테이너가 재시작되는데, Spring 은 컨텍스트를 캐시해
 * 재사용하므로 다음 클래스가 이미 내려간 컨테이너 주소로 접속하다 실패한다.
 *
 * <p>{@code @AutoConfigureMockMvc} 를 여기 두어 MockMvc 를 쓰지 않는 테스트도 같은 Spring 컨텍스트(캐시)를 쓴다.
 * 하위 클래스마다 설정이 다르면 컨텍스트가 따로 떠서 테스트가 그만큼 느려진다.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTestBase {

    @ServiceConnection
    static final JdbcDatabaseContainer<?> DATABASE = Boolean.getBoolean("test.oracle")
            ? new OracleContainer("gvenzl/oracle-free:23-slim-faststart")
            : createDefaultDatabase();

    private static JdbcDatabaseContainer<?> createDefaultDatabase() {
        return Boolean.getBoolean("test.mysql")
            ? new MySQLContainer("mysql:8.4").withCommand("--log-bin-trust-function-creators=ON")
            : new PostgreSQLContainer("postgres:17-alpine");
    }

    static {
        DATABASE.start();
    }

    /** 테스트 간 데이터가 공유되므로 아이디는 매번 고유하게: prefix + 임의 8자 */
    protected static String uniqueId(String prefix) {
        return prefix + UUID.randomUUID().toString().substring(0, 8);
    }
}
