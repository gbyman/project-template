package com.project.template.user.command;

/** 명령 모드 거부 사유 - 메시지가 그대로 운영자에게 출력된다 (비밀번호를 넣지 않는다) */
public class AdminCommandException extends RuntimeException {

    public AdminCommandException(String message) {
        super(message);
    }
}
