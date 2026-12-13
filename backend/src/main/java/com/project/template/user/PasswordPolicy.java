package com.project.template.user;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Pattern;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.util.Texts;

/**
 * 비밀번호 규칙 - 10자 이상 72바이트(UTF-8) 이하, 영문·숫자·특수문자 중 2종류 이상, 아이디와 같으면 안 됨.
 * 72바이트는 bcrypt 가 받을 수 있는 최대 길이다 (넘으면 해시 단계에서 예외).
 * <p>
 * 등록·초기화·변경에 적용하는 서버 정책이다. 기존 비밀번호로 로그인할 때는 저장된 해시를 확인한다.
 * API 요청은 {@link Password} 로 형식을 검사하고, 아이디 비교는 서비스·명령에서 {@link #violation(String, String)} 로 한다.
 */
public final class PasswordPolicy {

    static final int MIN_LENGTH = 10;
    /** bcrypt 입력 한도 (UTF-8 바이트) */
    static final int MAX_BYTES = 72;

    public static final String RULE_MESSAGE = "비밀번호는 " + MIN_LENGTH + "자 이상, UTF-8 기준 " + MAX_BYTES
            + "바이트 이하여야 하며 영문·숫자·특수문자 중 2종류 이상을 포함해야 합니다.";
    public static final String SAME_AS_LOGIN_ID_MESSAGE = "비밀번호는 아이디와 같을 수 없습니다.";
    public static final String SAME_AS_CURRENT_MESSAGE = "새 비밀번호가 현재 비밀번호와 같습니다.";

    private static final Pattern LETTER = Pattern.compile("[A-Za-z]");
    private static final Pattern DIGIT = Pattern.compile("[0-9]");
    /** 특수문자 = 영문·숫자·유니코드 공백이 아닌 문자. 공백과 BOM은 길이에만 포함한다. */
    private static final Pattern SPECIAL = Pattern.compile("[^A-Za-z0-9\\s\\uFEFF]", Pattern.UNICODE_CHARACTER_CLASS);

    private PasswordPolicy() {
    }

    /** 형식 위반 사유 (없으면 empty) */
    public static Optional<String> violation(String password) {
        if (password == null || Texts.length(password) < MIN_LENGTH
                || password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            return Optional.of(RULE_MESSAGE);
        }
        int kinds = 0;
        for (Pattern kind : new Pattern[]{LETTER, DIGIT, SPECIAL}) {
            if (kind.matcher(password).find()) {
                kinds++;
            }
        }
        return kinds >= 2 ? Optional.empty() : Optional.of(RULE_MESSAGE);
    }

    /** 형식 + 아이디와 같은지 */
    public static Optional<String> violation(String password, String loginId) {
        return violation(password).or(() -> password.equals(loginId)
                ? Optional.of(SAME_AS_LOGIN_ID_MESSAGE) : Optional.empty());
    }

    /** 위반이면 field 의 입력 오류(400 INVALID_INPUT)로 거부 - 프론트 폼이 해당 칸에 사유를 표시한다 */
    public static void require(String password, String loginId, String field) {
        violation(password, loginId).ifPresent(reason -> {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT, field, reason);
        });
    }
}
