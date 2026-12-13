package com.project.template.common.util;

/** 문자열 정리 - 빈 값 판단, 글자(코드 포인트) 단위 길이·자르기 */
public final class Texts {

    private Texts() {
    }

    /** null 이거나 비었거나 공백뿐인가 */
    public static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** 비었거나 공백뿐이면 null, 아니면 그대로 */
    public static String blankToNull(String value) {
        return isBlank(value) ? null : value;
    }

    /** 비었거나 공백뿐이면 null, 아니면 앞뒤 공백을 뗀 값 (사용자 입력 검색 조건) */
    public static String stripToNull(String value) {
        return isBlank(value) ? null : value.strip();
    }

    /** 글자 수 - 코드 포인트 기준이라 이모지 같은 서로게이트 쌍도 한 글자 (DB 컬럼 길이 단위와 같다). null 은 0 */
    public static int length(String value) {
        return value == null ? 0 : value.codePointCount(0, value.length());
    }

    /** 앞에서 max 글자(코드 포인트)까지. UTF-16 단위로 자르면 이모지가 반으로 잘려 깨진다 */
    public static String truncate(String value, int max) {
        if (value == null || value.length() <= max || length(value) <= max) {
            return value;
        }
        return value.substring(0, value.offsetByCodePoints(0, max));
    }
}
