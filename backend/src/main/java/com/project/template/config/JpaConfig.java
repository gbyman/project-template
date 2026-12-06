package com.project.template.config;

import java.util.Optional;

import com.project.template.security.SecurityUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * JPA 설정.
 * <p>
 * JPA + MyBatis 공존 원칙 (docs/CONVENTIONS.md):
 * <ul>
 *   <li>트랜잭션 매니저는 Boot 기본 JpaTransactionManager 하나만 사용.
 *       JpaTransactionManager 가 JDBC Connection 을 바인딩하므로 MyBatis(SqlSessionTemplate)도
 *       같은 커넥션/트랜잭션에 참여한다. → {@code @Transactional} 하나로 둘 다 커밋/롤백.</li>
 *   <li>CUD/단건 조회 = JPA, 복잡한 조회/통계/엑셀 = MyBatis</li>
 *   <li>같은 트랜잭션에서 JPA 로 변경 후 MyBatis 로 조회하면 flush 전이라 안 보일 수 있다
 *       → MyBatis 조회 전 {@code entityManager.flush()} 또는 repository.saveAndFlush()</li>
 * </ul>
 */
@Configuration
@EnableJpaAuditing(auditorAwareRef = "auditorAware")
public class JpaConfig {

    public static final String SYSTEM_USER = "system";

    @Bean
    public AuditorAware<String> auditorAware() {
        return () -> Optional.of(SecurityUtils.currentLoginId().orElse(SYSTEM_USER));
    }
}
