package com.project.template;

import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * 통합 테스트 베이스 - Testcontainers 로 실제 PostgreSQL 기동 (Docker 필요).
 * Docker 가 없는 환경: ./gradlew test -PexcludeIntegration
 *
 * <p>싱글턴 컨테이너: JVM 당 한 번만 띄우고 모든 테스트 클래스가 공유한다 (종료 시 Ryuk 가 정리).
 * {@code @Testcontainers/@Container} 를 쓰면 클래스마다 컨테이너가 재시작되는데, Spring 은 컨텍스트를 캐시해
 * 재사용하므로 다음 클래스가 이미 내려간 컨테이너 주소로 접속하다 실패한다.
 */
@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
public abstract class IntegrationTestBase {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    static {
        POSTGRES.start();
    }
}
