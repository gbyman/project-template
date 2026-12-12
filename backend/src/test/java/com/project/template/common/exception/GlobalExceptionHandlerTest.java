package com.project.template.common.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.project.template.common.audit.AuditLogWriter;
import com.project.template.security.SecurityMetrics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

class GlobalExceptionHandlerTest {

    @Test
    @SuppressWarnings("unchecked")
    void mapsOptimisticLockingFailureTo409Conflict() {
        ObjectProvider<SecurityMetrics> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable(org.mockito.ArgumentMatchers.any())).thenReturn(SecurityMetrics.noop());
        GlobalExceptionHandler handler = new GlobalExceptionHandler(mock(AuditLogWriter.class), provider);

        var response = handler.handleOptimisticLock(new ObjectOptimisticLockingFailureException("Order", 42L));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().error().code()).isEqualTo(CommonErrorCode.CONFLICT.code());
        assertThat(response.getBody().error().message()).contains("다른 사용자가 먼저 수정");
    }
}
