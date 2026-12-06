package com.project.template.common.audit;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.project.template.common.crypto.AesGcmCipher;
import com.project.template.config.properties.AppProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 감사 로그 HMAC-SHA256 체인. 각 행의 hash = HMAC(키, 앞 행 hash + 이 행의 모든 칸).
 * <p>
 * 키는 {@code app.crypto.aes-key} 에서 파생한다 ({@code HMAC(aesKey, "audit-log-chain")}) - DB 권한만 가진 사람은
 * 행을 고친 뒤 체인을 다시 만들 수 없다. AES 키를 바꾸면 그 이전 체인은 옛 키로만 확인된다 (docs/DEPLOY.md).
 * <p>
 * 정규화: 칸마다 null 은 {@code ~}, 값은 {@code 길이:값}, 칸 사이는 {@code |} - 구분자를 값에 넣어 다른 행과 같은 문자열을
 * 만들 수 없다. 일시는 마이크로초까지 (PostgreSQL TIMESTAMP 정밀도).
 */
@Component
public class AuditChain {

    /** 첫 행의 prev_hash */
    public static final String GENESIS = "0".repeat(64);

    private static final String ALGORITHM = "HmacSHA256";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS");

    /**
     * 키를 넣어 둔 Mac 원본. Mac 은 스레드 안전하지 않아 해시마다 복제해 쓴다 - 요청이 가상 스레드라 ThreadLocal 로는
     * 재사용되지 않고, 복제는 provider 조회·키 설정을 다시 하지 않는다.
     */
    private final Mac prototype;

    @Autowired
    public AuditChain(AppProperties properties) {
        this(AesGcmCipher.decodeKey(properties));
    }

    AuditChain(byte[] aesKey) {
        byte[] chainKey = newMac(aesKey).doFinal("audit-log-chain".getBytes(StandardCharsets.UTF_8));
        this.prototype = newMac(chainKey);
    }

    /** 행의 hash 계산 (id·저장된 hash 는 넣지 않는다) */
    public String hash(AuditLogEntry e) {
        String canonical = String.join("|",
                field(e.prevHash()),
                field(e.occurredAt() == null ? null : TIME.format(e.occurredAt())),
                field(e.actorId()),
                field(e.actorLoginId()),
                field(e.actorRole()),
                field(e.clientIp()),
                field(e.traceId()),
                field(e.action()),
                field(e.targetType()),
                field(e.targetIds()),
                field(e.targetCount()),
                field(e.reason()),
                field(e.result()),
                field(e.errorCode()),
                field(e.detail()));
        return HexFormat.of().formatHex(newMac().doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
    }

    private static String field(Object value) {
        if (value == null) {
            return "~";
        }
        String s = value.toString();
        return s.length() + ":" + s;
    }

    private Mac newMac() {
        try {
            return (Mac) prototype.clone();
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException("감사 로그 해시 계산 실패", e);
        }
    }

    private static Mac newMac(byte[] key) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(key, ALGORITHM));
            return mac;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("감사 로그 해시 계산 실패", e);
        }
    }
}
