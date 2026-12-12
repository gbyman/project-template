package com.project.template.common.util;

/** 빈 문자열 정리 - 비었거나 공백뿐이면 null */
public final class Texts {

    private Texts() {
    }

    /** 비었거나 공백뿐이면 null, 아니면 그대로 */
    public static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /** 비었거나 공백뿐이면 null, 아니면 앞뒤 공백을 뗀 값 (사용자 입력 검색 조건) */
    public static String stripToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
