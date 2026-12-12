package com.project.template.common.masking;

import java.util.regex.Pattern;

/**
 * 개인정보 마스킹 유틸 (개인정보보호법 / 금융권 보안 가이드 대응).
 *
 * <h3>1) 필드 단위 마스킹 - 화면/응답 노출용</h3>
 * <pre>
 * maskName("홍길동")            → 홍*동
 * maskPhone("010-1234-5678")   → 010-****-5678
 * maskEmail("americano@a.com") → am*******@a.com
 * maskRrn("900101-1234567")    → 900101-1******
 * maskCardNumber("1234-5678-9012-3456") → 1234-****-****-3456
 * maskAccount("110-123-456789") → 110-***-***789
 * </pre>
 *
 * <h3>2) 자유 텍스트 마스킹 - 로그용</h3>
 * {@link #maskAll(String)}: 문자열 안의 주민번호/카드번호/전화번호/이메일/비밀번호·토큰 필드를 패턴으로 찾아 마스킹.
 */
public final class MaskingUtils {

    private static final char MASK = '*';

    // 순서 중요: 주민번호/카드번호 → 전화번호 → 이메일 (숫자 패턴 겹침 방지)
    // YYMMDD 의 월/일 범위를 검사해 epoch millis(13자리) 같은 숫자의 오탐을 줄인다
    private static final Pattern RRN = Pattern.compile(
            "(?<!\\d)(\\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\\d|3[01]))[-\\s]?([1-8])\\d{6}(?!\\d)");
    private static final Pattern CARD = Pattern.compile("(?<!\\d)(\\d{4})[-\\s]?\\d{4}[-\\s]?\\d{4}[-\\s]?(\\d{4})(?!\\d)");
    private static final Pattern MOBILE = Pattern.compile("(?<!\\d)(01[016789])[-.\\s]?(\\d{3,4})[-.\\s]?(\\d{4})(?!\\d)");
    // 로컬 파트는 이어진 글자의 맨 앞에서만 시작(lookbehind)하고 길이를 RFC 한도(64)로 묶는다 -
    // 안 그러면 긴 글자 줄 뒤의 @ 에서 시작 위치마다 되짚어 시간이 제곱으로 는다 (요청 하나로 CPU 수 초)
    private static final Pattern EMAIL = Pattern.compile(
            "(?<![A-Za-z0-9._%+-])([A-Za-z0-9._%+-]{1,2})[A-Za-z0-9._%+-]{0,62}(@[A-Za-z0-9.-]{1,253}\\.[A-Za-z]{2,})");
    /** 값을 남기면 안 되는 이름 (부분 일치: newPassword, accessToken, api_key 등). 로그·감사 로그·검증 오류가 함께 쓴다 */
    private static final String SECRET_WORD = "(?:password|passwd|pwd|token|secret|api_?key|signature)";
    private static final Pattern SECRET_NAME = Pattern.compile(SECRET_WORD, Pattern.CASE_INSENSITIVE);
    private static final Pattern SECRET_JSON_FIELD = Pattern.compile(
            // 값 안의 이스케이프된 따옴표(\")에서 멈추지 않는다 - 멈추면 그 뒤가 로그에 남는다.
            // 소유 수량자(*+)로 쓴다: (a|b)* 형태는 글자마다 재귀해 긴 값에서 StackOverflowError (감사 기록 유실)
            "(\"\\w*" + SECRET_WORD + "\\w*\"\\s*:\\s*\")[^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+(\")",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SECRET_QUERY_PARAM = Pattern.compile(
            "(" + SECRET_WORD + "\\w*=)[^&\\s]*", Pattern.CASE_INSENSITIVE);
    private static final Pattern BEARER = Pattern.compile("(Bearer\\s+)[A-Za-z0-9._~+/=-]+");

    private MaskingUtils() {
    }

    // ------------------------------------------------------------------
    // 로그용 자유 텍스트 마스킹
    // ------------------------------------------------------------------

    public static String maskAll(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        // 로그 이벤트의 모든 문자열 필드를 거치므로, 맞을 수 없는 패턴은 건너뛴다 (결과는 전부 돌린 것과 같다)
        String result = text;
        if (SECRET_NAME.matcher(text).find()) {
            result = SECRET_JSON_FIELD.matcher(result).replaceAll("$1****$2");
            result = SECRET_QUERY_PARAM.matcher(result).replaceAll("$1****");
        }
        if (text.contains("Bearer")) {
            result = BEARER.matcher(result).replaceAll("$1****");
        }
        if (containsDigit(text)) {
            result = RRN.matcher(result).replaceAll("$1-$2******");
            result = CARD.matcher(result).replaceAll("$1-****-****-$2");
            result = MOBILE.matcher(result).replaceAll("$1-****-$3");
        }
        if (text.indexOf('@') >= 0) {
            result = EMAIL.matcher(result).replaceAll("$1***$2");
        }
        return result;
    }

    private static boolean containsDigit(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '0' && c <= '9') {
                return true;
            }
        }
        return false;
    }

    /** 이름만 보고 값을 숨겨야 하는지 (쿼리 파라미터·필드 이름) */
    public static boolean isSecretName(String name) {
        return name != null && SECRET_NAME.matcher(name).find();
    }

    // ------------------------------------------------------------------
    // 필드 단위 마스킹
    // ------------------------------------------------------------------

    /** 이름: 2자 → 홍*, 3자 → 홍*동, 4자 이상 → 남**수 (첫/끝 글자만 노출) */
    public static String maskName(String name) {
        if (isBlank(name)) {
            return name;
        }
        String n = name.strip();
        int len = n.codePointCount(0, n.length());
        if (len == 1) {
            return n;
        }
        if (len == 2) {
            return n.substring(0, n.offsetByCodePoints(0, 1)) + MASK;
        }
        int firstEnd = n.offsetByCodePoints(0, 1);
        int lastStart = n.offsetByCodePoints(0, len - 1);
        return n.substring(0, firstEnd) + String.valueOf(MASK).repeat(len - 2) + n.substring(lastStart);
    }

    /** 휴대폰/일반전화: 가운데 자리 마스킹 */
    public static String maskPhone(String phone) {
        if (isBlank(phone)) {
            return phone;
        }
        String digits = phone.replaceAll("\\D", "");
        if (digits.length() < 9) {
            return maskTail(phone, 4);
        }
        String head = digits.startsWith("02") ? "02" : digits.substring(0, 3);
        String tail = digits.substring(digits.length() - 4);
        int middleLen = digits.length() - head.length() - 4;
        return head + "-" + String.valueOf(MASK).repeat(middleLen) + "-" + tail;
    }

    /** 이메일: 로컬파트 앞 2자만 노출 */
    public static String maskEmail(String email) {
        if (isBlank(email) || !email.contains("@")) {
            return email;
        }
        int at = email.indexOf('@');
        String local = email.substring(0, at);
        int visible = Math.min(2, local.length());
        return local.substring(0, visible) + String.valueOf(MASK).repeat(Math.max(local.length() - visible, 1))
                + email.substring(at);
    }

    /** 주민/외국인등록번호: 생년월일 + 성별자리만 노출 */
    public static String maskRrn(String rrn) {
        if (isBlank(rrn)) {
            return rrn;
        }
        String digits = rrn.replaceAll("\\D", "");
        if (digits.length() != 13) {
            return maskTail(rrn, 7);
        }
        return digits.substring(0, 6) + "-" + digits.charAt(6) + "******";
    }

    /** 카드번호: 앞 4자리, 뒤 4자리만 노출 */
    public static String maskCardNumber(String card) {
        if (isBlank(card)) {
            return card;
        }
        String digits = card.replaceAll("\\D", "");
        if (digits.length() < 12) {
            return maskTail(card, 4);
        }
        return digits.substring(0, 4) + "-****-****-" + digits.substring(digits.length() - 4);
    }

    /** 계좌번호: 앞 3자리, 뒤 3자리만 노출하고 구분자(-)는 유지 */
    public static String maskAccount(String account) {
        if (isBlank(account)) {
            return account;
        }
        int total = (int) account.chars().filter(Character::isDigit).count();
        StringBuilder sb = new StringBuilder(account.length());
        int idx = 0;
        for (char c : account.toCharArray()) {
            if (Character.isDigit(c)) {
                sb.append(idx < 3 || idx >= total - 3 ? c : MASK);
                idx++;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** 뒤에서 n 자리 마스킹 (형식을 알 수 없을 때 fallback) */
    public static String maskTail(String value, int n) {
        if (isBlank(value)) {
            return value;
        }
        int keep = Math.max(value.length() - n, 0);
        return value.substring(0, keep) + String.valueOf(MASK).repeat(value.length() - keep);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
