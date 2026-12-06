package com.project.template.common.audit;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.project.template.config.properties.AppProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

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

    private final byte[] chainKey;

    @Autowired
    public AuditChain(AppProperties properties) {
        this(decodeAesKey(properties));
    }

    AuditChain(byte[] aesKey) {
        this.chainKey = hmac(aesKey, "audit-log-chain".getBytes(StandardCharsets.UTF_8));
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
        return HexFormat.of().formatHex(hmac(chainKey, canonical.getBytes(StandardCharsets.UTF_8)));
    }

    private static String field(Object value) {
        if (value == null) {
            return "~";
        }
        String s = value.toString();
        return s.length() + ":" + s;
    }

    private static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(key, ALGORITHM));
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("감사 로그 해시 계산 실패", e);
        }
    }

    private static byte[] decodeAesKey(AppProperties properties) {
        String encoded = properties.crypto() == null ? null : properties.crypto().aesKey();
        if (!StringUtils.hasText(encoded)) {
            throw new IllegalStateException("app.crypto.aes-key (AES_KEY) 가 설정되지 않았습니다.");
        }
        return Base64.getDecoder().decode(encoded);
    }
}
