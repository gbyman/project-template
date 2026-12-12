package com.project.template.common.util;

/**
 * 제어문자(CR·LF·NUL 등) 제거. 요청에서 온 값을 로그·감사 기록에 남길 때 쓴다 -
 * 개행이 있으면 텍스트 로그에 가짜 줄을 끼워 넣을 수 있고, NUL 은 PostgreSQL 이 거부한다.
 */
public final class ControlChars {

    private ControlChars() {
    }

    public static String strip(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value);
        if (text.chars().noneMatch(Character::isISOControl)) {
            return text;
        }
        return text.codePoints().filter(c -> !Character.isISOControl(c))
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }
}
