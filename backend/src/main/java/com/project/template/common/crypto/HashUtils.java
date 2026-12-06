package com.project.template.common.crypto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 단방향 해시 / 랜덤 토큰.
 * <ul>
 *   <li>refresh token 은 원문 대신 sha256 해시만 DB 에 저장</li>
 *   <li>암호화 컬럼 검색용 blind index (예: phone_hash = sha256(정규화된 전화번호 + pepper))</li>
 * </ul>
 * 비밀번호는 여기 말고 Spring Security PasswordEncoder(bcrypt) 를 쓴다.
 */
public final class HashUtils {

    private static final SecureRandom RANDOM = new SecureRandom();

    private HashUtils() {
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** URL-safe 랜덤 토큰 (byteLength=32 → 43자) */
    public static String randomToken(int byteLength) {
        byte[] bytes = new byte[byteLength];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
