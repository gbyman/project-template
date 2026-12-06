package com.project.template.security;

import org.springframework.security.access.AccessDeniedException;

/** 비밀번호 변경이 필요한 토큰(pwc)으로 허용되지 않은 API 호출 → 403 A103 */
public class PasswordChangeRequiredException extends AccessDeniedException {

    public PasswordChangeRequiredException() {
        super("password change required");
    }
}
