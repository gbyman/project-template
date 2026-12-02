package com.fde.template.auth.dto;

import com.fde.template.user.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(
            @NotBlank @Size(max = 50) String loginId,
            @NotBlank @Size(max = 100) String password) {
    }

    /** 응답 바디 - refresh token 은 cookie 로만 내려가고 바디에는 없다 */
    public record TokenResponse(String accessToken, long expiresIn, UserInfo user) {
    }

    /** 서비스 내부 결과 */
    public record TokenResult(String accessToken, long expiresIn, String refreshToken, UserInfo user) {
        public TokenResponse toResponse() {
            return new TokenResponse(accessToken, expiresIn, user);
        }
    }

    public record UserInfo(Long id, String loginId, String name, String role) {
        public static UserInfo from(User user) {
            return new UserInfo(user.getId(), user.getLoginId(), user.getName(), user.getRole().name());
        }
    }
}
