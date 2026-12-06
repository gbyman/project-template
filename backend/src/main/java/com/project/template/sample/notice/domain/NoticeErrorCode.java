package com.project.template.sample.notice.domain;

import com.project.template.common.exception.ErrorCode;
import org.springframework.http.HttpStatus;

/** 도메인별 에러코드 예시. prefix 를 도메인 약어로 (N = Notice) */
public enum NoticeErrorCode implements ErrorCode {

    NOTICE_NOT_FOUND(HttpStatus.NOT_FOUND, "N001", "공지사항을 찾을 수 없습니다."),
    NOTICE_ARCHIVED(HttpStatus.CONFLICT, "N002", "보관 처리된 공지사항은 수정할 수 없습니다."),
    NOTICE_FORBIDDEN(HttpStatus.FORBIDDEN, "N003", "작성자 또는 관리자만 수정할 수 있습니다.");

    private final HttpStatus status;
    private final String code;
    private final String message;

    NoticeErrorCode(HttpStatus status, String code, String message) {
        this.status = status;
        this.code = code;
        this.message = message;
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String message() {
        return message;
    }
}
