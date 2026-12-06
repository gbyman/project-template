package com.project.template.user;

import com.project.template.common.exception.ErrorCode;
import org.springframework.http.HttpStatus;

/** 사용자 관리 에러 코드 (U = User) */
public enum UserErrorCode implements ErrorCode {

    DUPLICATE_LOGIN_ID(HttpStatus.CONFLICT, "U001", "이미 사용 중인 아이디입니다."),
    CANNOT_DISABLE_ADMIN(HttpStatus.CONFLICT, "U002", "자기 자신이나 마지막 관리자는 사용 중지할 수 없습니다."),
    CANNOT_DEMOTE_ADMIN(HttpStatus.CONFLICT, "U003", "자기 자신이나 마지막 관리자의 권한은 낮출 수 없습니다.");

    private final HttpStatus status;
    private final String code;
    private final String message;

    UserErrorCode(HttpStatus status, String code, String message) {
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
