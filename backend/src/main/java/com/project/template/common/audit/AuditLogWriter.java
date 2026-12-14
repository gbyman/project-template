package com.project.template.common.audit;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.locks.ReentrantLock;

import com.project.template.common.audit.mapper.AuditLogMapper;
import com.project.template.common.masking.MaskingUtils;
import com.project.template.common.util.ControlChars;
import com.project.template.common.util.DateTimeUtils;
import com.project.template.common.util.Texts;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 감사 기록 쓰기. 별도 트랜잭션(REQUIRES_NEW) + DB 잠금 으로 직렬화해 체인이 갈라지지 않게 한다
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
    private final boolean emptyStringsAsNull;
    private final ReentrantLock localLock = new ReentrantLock(true);

    public AuditLogWriter(AuditLogMapper mapper, AuditChain chain, PlatformTransactionManager transactionManager,
                          @Value("${app.audit-empty-strings-as-null:false}") boolean emptyStringsAsNull) {
        this.emptyStringsAsNull = emptyStringsAsNull;
        this.mapper = mapper;
        this.chain = chain;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 예외를 던지지 않는다 */
    public void write(AuditEvent event) {
        // 인스턴스 안의 쓰기는 커넥션을 잡기 전에 줄 세운다 - DB 잠금 을 기다리는 동안 쓰기마다 커넥션을 쥐면
        // 로그인 실패·403 이 몰릴 때 풀이 고갈돼 상관없는 요청까지 멈춘다. 인스턴스 간 직렬화는 DB 잠금 이 맡는다.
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

    private AuditEvent sanitize(AuditEvent e) {
        return new AuditEvent(e.actorId(), cut(clean(e.actorLoginId()), 100), cut(clean(e.actorRole()), 20),
                cut(clean(e.clientIp()), 45), cut(clean(e.traceId()), 64), e.action(), cut(clean(e.targetType()), 50),
                clean(e.targetIds()), e.targetCount(),
                nullIfEmpty(sanitizeReason(e.reason())), e.result(),
                cut(clean(e.errorCode()), 20), cut(nullIfEmpty(MaskingUtils.maskAll(clean(e.detail()))), MAX_DETAIL));
    }

    private String sanitizeReason(String value) {
        return Texts.truncate(MaskingUtils.maskAll(clean(value)), AccessReason.MAX_LENGTH);
    }

    private String clean(String value) {
        return nullIfEmpty(ControlChars.strip(value));
    }

    private String nullIfEmpty(String value) {
        return emptyStringsAsNull && "".equals(value) ? null : value;
    }

    /** 컬럼 길이(글자 수)에 맞춰 자른다 */
    private static String cut(String value, int max) {
        return Texts.truncate(value, max);
    }
}
