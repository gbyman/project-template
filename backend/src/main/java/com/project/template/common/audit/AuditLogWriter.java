package com.project.template.common.audit;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.locks.ReentrantLock;

import com.project.template.common.audit.mapper.AuditLogMapper;
import com.project.template.common.masking.MaskingUtils;
import com.project.template.common.util.ControlChars;
import com.project.template.common.util.DateTimeUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 감사 기록 쓰기. 별도 트랜잭션(REQUIRES_NEW) + advisory lock 으로 직렬화해 체인이 갈라지지 않게 한다
 * (인스턴스 안에서는 커넥션을 잡기 전에 로컬 잠금으로 먼저 줄 세운다).
 * 일시는 잠금 안에서 찍는다 → id 순서 = 시간 순서 (무결성 확인이 id 순으로 걷는다).
 */
@Slf4j
@Component
public class AuditLogWriter {

    static final int MAX_DETAIL = 1000;

    private final AuditLogMapper mapper;
    private final AuditChain chain;
    private final TransactionTemplate tx;
    private final ReentrantLock localLock = new ReentrantLock(true);

    public AuditLogWriter(AuditLogMapper mapper, AuditChain chain, PlatformTransactionManager transactionManager) {
        this.mapper = mapper;
        this.chain = chain;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 예외를 던지지 않는다 */
    public void write(AuditEvent event) {
        // 인스턴스 안의 쓰기는 커넥션을 잡기 전에 줄 세운다 - advisory lock 을 기다리는 동안 쓰기마다 커넥션을 쥐면
        // 로그인 실패·403 이 몰릴 때 풀이 고갈돼 상관없는 요청까지 멈춘다. 인스턴스 간 직렬화는 advisory lock 이 맡는다.
        AuditEvent clean;
        try {
            clean = sanitize(event);   // 마스킹(정규식)은 잠금 밖에서 - 잠금을 쥔 시간 = 다른 감사 쓰기가 기다리는 시간
        } catch (RuntimeException | StackOverflowError e) {
            log.error("[Audit] sanitize failed action={} result={}", event.action(), event.result(), e);
            return;
        }
        localLock.lock();
        try {
            tx.executeWithoutResult(status -> {
                mapper.lockChain();
                String prev = mapper.lastHash();
                LocalDateTime now = DateTimeUtils.now().truncatedTo(ChronoUnit.MICROS);
                AuditLogEntry entry = AuditLogEntry.of(clean, now, prev == null ? AuditChain.GENESIS : prev);
                mapper.insert(entry.withHash(chain.hash(entry)));
            });
        } catch (RuntimeException e) {
            // 예외를 삼키는 유일한 곳: 기록 시점에 업무 요청은 이미 끝났다(응답 결정됨).
            // 감사 기록 실패가 업무 결과를 바꾸면 안 되므로 ERROR 로그(운영 알림 대상)만 남긴다.
            log.error("[Audit] write failed action={} actor={} result={}",
                    event.action(), clean(event.actorLoginId()), event.result(), e);
        } finally {
            localLock.unlock();
        }
    }

    private static AuditEvent sanitize(AuditEvent e) {
        return new AuditEvent(e.actorId(), cut(clean(e.actorLoginId()), 100), cut(clean(e.actorRole()), 20),
                cut(clean(e.clientIp()), 45), cut(clean(e.traceId()), 64), e.action(), cut(clean(e.targetType()), 50),
                clean(e.targetIds()), e.targetCount(),
                sanitizeReason(e.reason()), e.result(),
                cut(clean(e.errorCode()), 20), cut(MaskingUtils.maskAll(clean(e.detail())), MAX_DETAIL));
    }

    private static String sanitizeReason(String value) {
        String reason = MaskingUtils.maskAll(clean(value));
        int max = AccessReason.MAX_LENGTH;
        if (reason == null || reason.codePointCount(0, reason.length()) <= max) {
            return reason;
        }
        return reason.substring(0, reason.offsetByCodePoints(0, max));
    }

    private static String clean(String value) {
        return ControlChars.strip(value);   // NUL 은 PostgreSQL 이 거부해 insert 가 실패하고 기록이 사라진다
    }

    private static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
