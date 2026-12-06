package com.project.template.common.audit;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import com.project.template.common.audit.mapper.AuditLogMapper;
import com.project.template.common.masking.MaskingUtils;
import com.project.template.common.util.DateTimeUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 감사 기록 쓰기. 별도 트랜잭션(REQUIRES_NEW) + advisory lock 으로 직렬화해 체인이 갈라지지 않게 한다.
 * 일시는 잠금 안에서 찍는다 → id 순서 = 시간 순서 (무결성 확인이 id 순으로 걷는다).
 */
@Slf4j
@Component
public class AuditLogWriter {

    static final int MAX_DETAIL = 1000;
    static final int MAX_TARGET_IDS = 2000;

    private final AuditLogMapper mapper;
    private final AuditChain chain;
    private final TransactionTemplate tx;

    public AuditLogWriter(AuditLogMapper mapper, AuditChain chain, PlatformTransactionManager transactionManager) {
        this.mapper = mapper;
        this.chain = chain;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 예외를 던지지 않는다 */
    public void write(AuditEvent event) {
        try {
            tx.executeWithoutResult(status -> {
                mapper.lockChain();
                String prev = mapper.lastHash();
                LocalDateTime now = DateTimeUtils.now().truncatedTo(ChronoUnit.MICROS);
                AuditLogEntry entry = AuditLogEntry.of(sanitize(event), now, prev == null ? AuditChain.GENESIS : prev);
                mapper.insert(entry.withHash(chain.hash(entry)));
            });
        } catch (RuntimeException e) {
            // 예외를 삼키는 유일한 곳: 기록 시점에 업무 요청은 이미 끝났다(응답 결정됨).
            // 감사 기록 실패가 업무 결과를 바꾸면 안 되므로 ERROR 로그(운영 알림 대상)만 남긴다.
            log.error("[Audit] write failed action={} actor={} result={}",
                    event.action(), event.actorLoginId(), event.result(), e);
        }
    }

    private static AuditEvent sanitize(AuditEvent e) {
        return new AuditEvent(e.actorId(), cut(e.actorLoginId(), 100), cut(e.actorRole(), 20), cut(e.clientIp(), 45),
                cut(e.traceId(), 64), e.action(), cut(e.targetType(), 50), cut(e.targetIds(), MAX_TARGET_IDS),
                e.targetCount(), cut(MaskingUtils.maskAll(e.reason()), AccessReason.MAX_LENGTH), e.result(), cut(e.errorCode(), 20),
                cut(MaskingUtils.maskAll(e.detail()), MAX_DETAIL));
    }

    private static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
