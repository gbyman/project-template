package com.project.template.auth.dto;

import com.project.template.user.Password;
import com.project.template.user.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(
            // 계정 아이디 형식만 받는다 - 입력값이 로그·감사 기록에 남으므로 개행이나 잘못 친 비밀번호가 들어가지 않게
            @NotBlank @Pattern(regexp = User.LOGIN_ID_REGEX, message = User.LOGIN_ID_MESSAGE) String loginId,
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

    public record UserInfo(Long id, String loginId, String name, String role, boolean passwordChangeRequired) {
        public static UserInfo from(User user) {
            return new UserInfo(user.getId(), user.getLoginId(), user.getName(), user.getRole().name(),
                    user.isPasswordChangeRequired());
        }
    }

    /** 본인 비밀번호 변경. 아이디·현재 비밀번호와 같은지는 서비스에서 검사 */
    public record PasswordChangeRequest(
            @NotBlank @Size(max = 100) String currentPassword,
            @NotBlank @Password String newPassword) {
    }
}
