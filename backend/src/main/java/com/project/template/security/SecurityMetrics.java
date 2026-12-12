package com.project.template.security;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 보안 알림(OWASP A09:2025 Security Logging and Alerting)용 Micrometer 카운터.
 * {@code /actuator/prometheus} · {@code /actuator/metrics} 로 노출되어 모니터링/알림 규칙(Prometheus/Alertmanager 등)에 연결한다.
 */
@Component
public class SecurityMetrics {

    public static final String LOGIN_FAILURE = "security.auth.login.failure";
    public static final String REFRESH_REUSE = "security.auth.refresh.reuse_detected";
    public static final String ACCESS_DENIED = "security.access.denied";

    private final MeterRegistry registry;
    private final Counter refreshReuseCounter;
    private final Counter accessDeniedCounter;

    @Autowired
    public SecurityMetrics(ObjectProvider<MeterRegistry> registryProvider) {
        this(registryProvider.getIfAvailable(SimpleMeterRegistry::new));
    }

    public SecurityMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.refreshReuseCounter = Counter.builder(REFRESH_REUSE)
                .description("Rotated refresh token reuse detections (possible token theft)")
                .register(registry);
        this.accessDeniedCounter = Counter.builder(ACCESS_DENIED)
                .description("Authorization denials (HTTP 403)")
                .register(registry);
    }

    public static SecurityMetrics noop() {
        return new SecurityMetrics(new SimpleMeterRegistry());
    }

    /** @param reason unknown_user | locked | invalid_password | disabled */
    public void recordLoginFailure(String reason) {
        Counter.builder(LOGIN_FAILURE)
                .description("Failed login attempts by reason")
                .tag("reason", reason)
                .register(registry)
                .increment();
    }

    public void recordRefreshReuseDetected() {
        refreshReuseCounter.increment();
    }

    public void recordAccessDenied() {
        accessDeniedCounter.increment();
    }
}
