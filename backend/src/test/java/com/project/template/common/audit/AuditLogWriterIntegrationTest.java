package com.project.template.common.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.Statement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import javax.sql.DataSource;

import com.project.template.IntegrationTestBase;
import com.project.template.common.audit.mapper.AuditLogMapper;
import com.project.template.common.util.ParallelUtils;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ColumnMapRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;

/** audit_log 추가 전용 테이블 + HMAC 체인 쓰기 */
@ExtendWith(OutputCaptureExtension.class)
class AuditLogWriterIntegrationTest extends IntegrationTestBase {

    @Autowired
    AuditLogWriter writer;

    @Autowired
    AuditChain chain;

    @Autowired
    AuditLogMapper mapper;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    DataSource dataSource;

    private static AuditEvent event(String action, String traceId, String detail) {
        return new AuditEvent(1L, "writer-test", "ADMIN", "127.0.0.1", traceId, action, "USER", "a,b", 2,
                null, AuditResult.SUCCESS, null, detail);
    }

    private List<Map<String, Object>> rowsForTrace(String traceId) {
        return jdbc.query("SELECT * FROM audit_log WHERE trace_id = ? ORDER BY id", new ColumnMapRowMapper() {
            @Override
            protected Object getColumnValue(ResultSet row, int index) throws SQLException {
                return "target_ids".equalsIgnoreCase(row.getMetaData().getColumnLabel(index))
                        ? row.getString(index) : super.getColumnValue(row, index);
            }
        }, traceId);
    }

    private String hashBefore(long id) {
        String hash = mapper.hashBefore(id);
        return hash == null ? AuditChain.GENESIS : hash;
    }

    private AuditLogEntry toEntry(Map<String, Object> row) {
        return mapper.findById(((Number) row.get("id")).longValue());
    }

    private long appendRow(String detail) {
        String traceId = UUID.randomUUID().toString();
        writer.write(event("TEST_WRITE", traceId, detail));
        List<Map<String, Object>> rows = rowsForTrace(traceId);
        assertThat(rows).as("audit row for trace %s", traceId).hasSize(1);
        return ((Number) rows.getFirst().get("id")).longValue();
    }

    @Test
    void appendsWithChainedHashes() {
        String traceId = UUID.randomUUID().toString();
        writer.write(event("TEST_WRITE", traceId, "chain start"));
        writer.write(event("TEST_WRITE", traceId, "chain next"));

        List<Map<String, Object>> rows = rowsForTrace(traceId);
        assertThat(rows).hasSize(2);
        for (Map<String, Object> row : rows) {
            AuditLogEntry entry = toEntry(row);
            assertThat(entry.prevHash()).isEqualTo(hashBefore(entry.id()));
            assertThat(chain.hash(entry)).isEqualTo(entry.hash());
            assertThat(entry.occurredAt()).isNotNull();
            assertThat(entry.result()).isEqualTo("SUCCESS");
            assertThat(entry.targetIds()).isEqualTo("a,b");
        }
    }

    @Test
    void emptyDetailSurvivesRoundTripInTheChain() {
        var entry = mapper.findById(appendRow(""));
        assertThat(chain.hash(entry)).isEqualTo(entry.hash());
    }

    @Test
    void updateIsRejected() {
        long id = appendRow("update guard");
        assertThatThrownBy(() -> jdbc.update("UPDATE audit_log SET detail = 'x' WHERE id = ?", id))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("audit_log 는 추가만 할 수 있습니다");
    }

    @Test
    void deleteIsRejected() {
        long id = appendRow("delete guard");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_log WHERE id = ?", id))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("audit_log 는 추가만 할 수 있습니다");
    }

    @Test
    void truncateIsRejected() {
        // UUID 일부가 카드번호 패턴과 일치해 detail이 마스킹되어도 행을 찾을 수 있어야 한다.
        long id = appendRow("any-abcd1234-5678-4123-8123-abcdefabcdef");
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE TABLE audit_log"))
                .isInstanceOf(DataAccessException.class)
                .rootCause()
                .hasMessageContaining(Boolean.getBoolean("test.mysql") ? "foreign key" : "audit_log 는 추가만 할 수 있습니다 (TRUNCATE)");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE id = ?", Long.class, id)).isEqualTo(1L);
    }

    @Test
    void writeFailureIsSwallowed(CapturedOutput output) {
        String traceId = UUID.randomUUID().toString();
        writer.write(event("X".repeat(51), traceId, "rejected write"));   // action VARCHAR(50) 초과 → DB 오류

        assertThat(rowsForTrace(traceId)).isEmpty();
        assertThat(output.getAll()).contains("[Audit] write failed");
    }

    @Test
    void secretsInDetailAreMasked() {
        String traceId = UUID.randomUUID().toString();
        writer.write(event("TEST_WRITE", traceId, "password=Secret123! phone=010-1234-5678"));
        String detail = (String) rowsForTrace(traceId).getFirst().get("detail");
        assertThat(detail).doesNotContain("Secret123!").doesNotContain("1234-5678").contains("010-****-5678");
    }

    @Test
    void controlCharactersAreStrippedSoTheRowIsStillWritten() {
        // PostgreSQL 은 text 의 NUL(0x00) 을 거부한다 - 그대로 넣으면 insert 가 실패하고 write() 가 삼켜 기록이 사라진다
        String traceId = UUID.randomUUID().toString();
        writer.write(new AuditEvent(1L, "writer\u0000test", "ADMIN", "127.0.0.1", traceId, "TEST_WRITE", "USER",
                "a\u0000b", 2, "why\u0000", AuditResult.SUCCESS, null, "fixture q=\u0000x\r\ny"));

        List<Map<String, Object>> rows = rowsForTrace(traceId);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst()).containsEntry("actor_login_id", "writertest")
                .containsEntry("target_ids", "ab").containsEntry("reason", "why")
                .containsEntry("detail", "fixture q=xy");
    }

    @Test
    void longTargetListIsStoredInFull() {
        // 목록 한 페이지(최대 1000건)의 대상 아이디(최대 50자)가 잘리지 않아야 접속기록에서 정보주체가 빠지지 않는다
        String traceId = UUID.randomUUID().toString();
        String targetIds = String.join(",", IntStream.range(0, 1000).mapToObj(i -> "u" + "x".repeat(45) + i).toList());
        writer.write(new AuditEvent(1L, "writer-test", "ADMIN", "127.0.0.1", traceId, "TEST_WRITE", "USER",
                targetIds, 1000, null, AuditResult.SUCCESS, null, "long target list"));

        assertThat(rowsForTrace(traceId).getFirst()).containsEntry("target_ids", targetIds);
    }

    @Test
    void writersWaitingForTheChainLockDoNotHoldPoolConnections() throws Exception {
        // 다른 인스턴스가 체인 잠금을 쥔 상황: 대기하는 쓰기마다 커넥션을 잡으면 요청이 몰릴 때 풀이 고갈된다
        HikariPoolMXBean pool = ((HikariDataSource) dataSource).getHikariPoolMXBean();
        String traceId = UUID.randomUUID().toString();
        List<Thread> threads;
        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (Statement st = holder.createStatement()) {
                st.execute((Boolean.getBoolean("test.mysql") || Boolean.getBoolean("test.oracle"))
                        ? "SELECT id FROM audit_chain_guard WHERE id = 1 FOR UPDATE"
                        : "SELECT pg_advisory_xact_lock(7240011)");
            }
            threads = IntStream.range(0, 5)
                    .mapToObj(i -> Thread.ofVirtual().start(() ->
                            writer.write(event("TEST_WRITE", traceId, "waiting " + i))))
                    .toList();
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (pool.getActiveConnections() < 2 && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            Thread.sleep(500);
            // 모든 쓰기가 실제로 advisory lock 에 막혀 대기 중이어야 하며, 커넥션은 holder 1개 + 대기자 1개까지만 사용
            assertThat(threads).allMatch(Thread::isAlive);
            assertThat(rowsForTrace(traceId)).isEmpty();
            assertThat(pool.getActiveConnections()).isBetween(2, 3);
            holder.rollback();
        }
        for (Thread t : threads) {
            t.join(10_000);
        }
        assertThat(rowsForTrace(traceId)).hasSize(5);
    }

    @Test
    void concurrentWritesKeepChain() {
        String traceId = UUID.randomUUID().toString();
        ParallelUtils.runConcurrently(IntStream.range(0, 20).boxed().toList(),
                i -> writer.write(event("TEST_WRITE", traceId, "concurrent " + i)), 20);

        List<Map<String, Object>> rows = rowsForTrace(traceId);
        assertThat(rows).hasSize(20);
        for (Map<String, Object> row : rows) {
            AuditLogEntry entry = toEntry(row);
            assertThat(entry.prevHash()).as("row %d", entry.id()).isEqualTo(hashBefore(entry.id()));
            assertThat(chain.hash(entry)).isEqualTo(entry.hash());
        }
    }
}
