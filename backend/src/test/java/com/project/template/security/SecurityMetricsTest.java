package com.project.template.security;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

class SecurityMetricsTest {

    @Test
    void incrementsSecurityCountersByEventAndReason() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        SecurityMetrics metrics = new SecurityMetrics(registry);

        metrics.recordLoginFailure("invalid_password");
        metrics.recordLoginFailure("invalid_password");
        metrics.recordLoginFailure("locked");
        metrics.recordRefreshReuseDetected();
        metrics.recordAccessDenied();

        assertThat(registry.get(SecurityMetrics.LOGIN_FAILURE).tag("reason", "invalid_password").counter().count()).isEqualTo(2.0);
        assertThat(registry.get(SecurityMetrics.LOGIN_FAILURE).tag("reason", "locked").counter().count()).isEqualTo(1.0);
        assertThat(registry.get(SecurityMetrics.REFRESH_REUSE).counter().count()).isEqualTo(1.0);
        assertThat(registry.get(SecurityMetrics.ACCESS_DENIED).counter().count()).isEqualTo(1.0);
    }
}
