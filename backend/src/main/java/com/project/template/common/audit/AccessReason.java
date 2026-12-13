package com.project.template.common.audit;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.util.ControlChars;
import com.project.template.common.util.Texts;

/**
 * 개인정보 다운로드 사유 - {@code X-Access-Reason} 헤더 (프론트가 encodeURIComponent 로 보낸다. 헤더는 ASCII 만 안전).
 * {@code @AuditLog(requireReason = true)} 인 API 는 핸들러 실행 전에 이 검사를 통과해야 한다.
 */
public final class AccessReason {

    public static final String HEADER = "X-Access-Reason";
    public static final int MAX_LENGTH = 500;
    public static final String MISSING_MESSAGE = "개인정보 다운로드 사유를 입력하세요.";
    public static final String TOO_LONG_MESSAGE = "사유는 " + MAX_LENGTH + "자 이하여야 합니다.";

    private static final String FIELD = "reason";

    private AccessReason() {
    }

    /** 디코드 후 제어문자와 앞뒤 공백을 제거한 사유. 비어 있거나 500자를 넘으면 400 C001 (fieldErrors reason) */
    public static String require(String rawHeader) {
        String reason = decode(rawHeader);
        if (reason == null || reason.codePoints().allMatch(cp -> Character.isWhitespace(cp) || Character.isSpaceChar(cp))) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT, FIELD, MISSING_MESSAGE);
        }
        if (Texts.length(reason) > MAX_LENGTH) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT, FIELD, TOO_LONG_MESSAGE);
        }
        return reason;
    }

    private static String decode(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return ControlChars.strip(URLDecoder.decode(raw, StandardCharsets.UTF_8)).strip();
        } catch (IllegalArgumentException e) {
            return null;   // 잘못된 인코딩은 사유 없음과 같게 거부한다
        }
    }
}
