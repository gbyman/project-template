package com.project.template.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.project.template.common.db.DatabaseVendor;
import java.sql.Connection;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;

class BatchLaunchLockTest {

    /** 해제 실패가 등록 결과(성공·ALREADY_RUNNING)를 덮어쓰면 안 된다 - false 로 알리고 호출 측이 연결을 버린다 */
    @Test
    void mysqlReleaseFailureIsReportedNotThrown() throws Exception {
        Connection connection = mock(Connection.class);
        when(connection.prepareStatement(anyString())).thenThrow(new SQLException("connection reset"));

        assertThat(BatchLaunchLock.of(DatabaseVendor.MYSQL).release(connection, "job")).isFalse();
    }

    /** PostgreSQL 은 트랜잭션 잠금이라 rollback 으로 풀린다 - 따로 해제하지 않는다 */
    @Test
    void postgresReleaseIsNoOp() {
        Connection connection = mock(Connection.class);

        assertThat(BatchLaunchLock.of(DatabaseVendor.POSTGRESQL).release(connection, "job")).isTrue();
        verifyNoInteractions(connection);
    }
}
