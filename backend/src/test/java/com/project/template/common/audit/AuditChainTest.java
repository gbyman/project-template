package com.project.template.common.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

/** 감사 로그 HMAC 체인 - 같은 입력은 같은 해시, 어느 칸이 바뀌어도 해시가 달라진다 */
class AuditChainTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 6, 10, 0, 0, 123_456_000);

    private final AuditChain chain = new AuditChain(new byte[32]);

    private static AuditLogEntry entry(String prevHash, String actorLoginId, String actorRole, String detail) {
        return new AuditLogEntry(null, AT, 1L, actorLoginId, actorRole, "127.0.0.1", "trace-1", "LOGIN",
                "USER", "admin", 1, null, "SUCCESS", null, detail, prevHash, null);
    }

    private static AuditLogEntry entry(String prevHash, String detail) {
        return entry(prevHash, "admin", "ADMIN", detail);
    }

    @Test
    void sameInputSameHash() {
        String hash = chain.hash(entry(AuditChain.GENESIS, "a"));
        assertThat(hash).matches("^[0-9a-f]{64}$").isEqualTo(chain.hash(entry(AuditChain.GENESIS, "a")));
    }

    @Test
    void anyFieldChangesHash() {
        assertThat(chain.hash(entry(AuditChain.GENESIS, "a"))).isNotEqualTo(chain.hash(entry(AuditChain.GENESIS, "b")));
    }

    @Test
    void prevHashChangesHash() {
        assertThat(chain.hash(entry(AuditChain.GENESIS, "a"))).isNotEqualTo(chain.hash(entry("1".repeat(64), "a")));
    }

    @Test
    void nullAndEmptyDiffer() {
        assertThat(chain.hash(entry(AuditChain.GENESIS, null))).isNotEqualTo(chain.hash(entry(AuditChain.GENESIS, "")));
    }

    @Test
    void separatorCannotForge() {
        assertThat(chain.hash(entry(AuditChain.GENESIS, "a|b", null, "d")))
                .isNotEqualTo(chain.hash(entry(AuditChain.GENESIS, "a", "b", "d")));
    }

    @Test
    void idAndStoredHashAreNotHashed() {
        AuditLogEntry e = entry(AuditChain.GENESIS, "a");
        AuditLogEntry stored = new AuditLogEntry(99L, e.occurredAt(), e.actorId(), e.actorLoginId(), e.actorRole(),
                e.clientIp(), e.traceId(), e.action(), e.targetType(), e.targetIds(), e.targetCount(), e.reason(),
                e.result(), e.errorCode(), e.detail(), e.prevHash(), "f".repeat(64));
        assertThat(chain.hash(stored)).isEqualTo(chain.hash(e));
    }

    @Test
    void keyMatters() {
        byte[] other = new byte[32];
        other[0] = 1;
        assertThat(chain.hash(entry(AuditChain.GENESIS, "a")))
                .isNotEqualTo(new AuditChain(other).hash(entry(AuditChain.GENESIS, "a")));
    }
}
