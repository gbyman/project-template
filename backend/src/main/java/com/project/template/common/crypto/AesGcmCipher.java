package com.project.template.common.crypto;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.project.template.config.properties.AppProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * AES-256-GCM 양방향 암호화 (개인정보 컬럼 암호화용).
 * <p>
 * 출력 포맷: Base64( IV(12byte) || ciphertext+tag )
 * <ul>
 *   <li>매 호출마다 랜덤 IV → 같은 평문도 암호문이 달라짐 (= 암호문으로 검색 불가).
 *       검색이 필요한 컬럼은 {@link HashUtils#sha256Hex} 로 별도 해시 컬럼을 둔다.</li>
 *   <li>키는 반드시 환경변수/Key Vault 로 주입 ({@code AES_KEY}, Base64 32byte).</li>
 *   <li>고객사가 국정원 검증 암호모듈(ARIA/SEED, 상용 DB 암호화 솔루션)을 요구하면
 *       이 클래스를 교체하면 된다 (EncryptedStringConverter 는 그대로).</li>
 * </ul>
 */
@Component
public class AesGcmCipher {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;

    private final SecretKey key;
    private final SecureRandom random = new SecureRandom();

    public AesGcmCipher(AppProperties properties) {
        byte[] raw = decodeKey(properties);
        if (raw.length != 32) {
            throw new IllegalStateException("AES_KEY 는 Base64 인코딩된 32byte(256bit) 키여야 합니다.");
        }
        this.key = new SecretKeySpec(raw, "AES");
    }

    /** app.crypto.aes-key (Base64) 디코드. 없으면 시작 실패 (감사 로그 체인 키도 여기서 파생) */
    public static byte[] decodeKey(AppProperties properties) {
        String encoded = properties.crypto() == null ? null : properties.crypto().aesKey();
        if (!StringUtils.hasText(encoded)) {
            throw new IllegalStateException("app.crypto.aes-key (AES_KEY) 가 설정되지 않았습니다.");
        }
        return Base64.getDecoder().decode(encoded);
    }

    public String encrypt(String plainText) {
        if (plainText == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(
                    ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("암호화 실패", e);
        }
    }

    public String decrypt(String cipherText) {
        if (cipherText == null) {
            return null;
        }
        try {
            ByteBuffer buffer = ByteBuffer.wrap(Base64.getDecoder().decode(cipherText));
            byte[] iv = new byte[IV_LENGTH];
            buffer.get(iv);
            byte[] encrypted = new byte[buffer.remaining()];
            buffer.get(encrypted);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException | BufferUnderflowException e) {
            // BufferUnderflow: IV(12바이트)보다 짧은 값 - 앱 밖에서 넣은 빈 값·잘린 값
            throw new IllegalStateException("복호화 실패 (키 불일치 또는 데이터 손상)", e);
        }
    }
}
