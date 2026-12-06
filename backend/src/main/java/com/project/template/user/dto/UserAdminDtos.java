package com.project.template.user.dto;

import java.time.LocalDateTime;

import com.project.template.user.Password;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 관리자 사용자 관리 DTO */
public final class UserAdminDtos {

    private UserAdminDtos() {
    }

    // ---------------- Request ----------------

    /** 목록 검색 조건 (query string). keyword 는 아이디·이름 부분 검색 */
    public record UserSearchCondition(
            @Size(max = 100) String keyword,
            UserRole role,
            Boolean enabled) {
    }

    /** 관리자 등록 - 비밀번호는 첫 로그인 때 변경 강제. 아이디와 같은 비밀번호는 서비스에서 거부 */
    public record UserCreateRequest(
            @NotBlank @Pattern(regexp = User.LOGIN_ID_REGEX, message = User.LOGIN_ID_MESSAGE) String loginId,
            @NotBlank @Size(max = 50) String name,
            @Email @Size(max = 100) String email,
            @NotNull UserRole role,
            @NotBlank @Password String password) {
    }

    public record PasswordResetRequest(@NotBlank @Password String password) {
    }

    /** 권한 변경 - 같은 역할이면 아무것도 바꾸지 않는다 */
    public record RoleChangeRequest(@NotNull UserRole role) {
    }

    // ---------------- Response ----------------

    /** 목록 행 (MyBatis). 전화번호(암호화 컬럼)는 목록에 없다 */
    public record UserRow(
            Long id,
            String loginId,
            String name,
            String email,
            String role,
            boolean enabled,
            boolean locked,
            boolean passwordChangeRequired,
            LocalDateTime createdAt) {
    }
}
