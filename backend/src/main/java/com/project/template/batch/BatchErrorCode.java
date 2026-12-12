package com.project.template.batch;

import com.project.template.common.exception.ErrorCode;
import org.springframework.http.HttpStatus;

/** 배치 관리 에러 코드 (B = Batch) */
public enum BatchErrorCode implements ErrorCode {

    ALREADY_RUNNING(HttpStatus.CONFLICT, "B001", "이미 실행 중인 배치입니다."),
    NOT_RUNNING(HttpStatus.CONFLICT, "B002", "실행 중 상태가 아니라 정리할 수 없습니다."),
    /** 실행은 됐지만 COMPLETED 로 끝나지 않음 - 응답은 결과(200)를 그대로 주고 감사 기록만 FAILURE 로 남긴다 */
    JOB_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "B003", "배치가 정상적으로 끝나지 않았습니다."),
    LAUNCH_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "B500", "배치 실행에 실패했습니다.");

    private final HttpStatus status;
    private final String code;
    private final String message;

    BatchErrorCode(HttpStatus status, String code, String message) {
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
