package com.project.template.user.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import java.time.LocalDateTime;

import com.project.template.user.Password;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import io.swagger.v3.oas.annotations.media.Schema;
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

    /**
     * 목록 행 (MyBatis). 전화번호(암호화 컬럼)는 목록에 없다.
     * 이름·이메일은 마스킹하지 않는다 - 계정 관리 업무에 원문이 필요한 관리자 전용 화면이라는 의도한 예외 (MaskingSerializers 규칙).
     * 대신 조회는 접속기록(@AuditLog PERSONAL_DATA_VIEW), 엑셀은 사유 필수 기록, 요청자는 DB 로 ADMIN 재확인(ActiveAdminGuard).
     */
    public record UserRow(
            @Schema(requiredMode = REQUIRED) Long id,
            @Schema(requiredMode = REQUIRED) String loginId,
            @Schema(requiredMode = REQUIRED) String name,
            @Schema(requiredMode = REQUIRED, types = {"string", "null"}) String email,
            @Schema(requiredMode = REQUIRED) UserRole role,
            @Schema(requiredMode = REQUIRED) boolean enabled,
            @Schema(requiredMode = REQUIRED) boolean locked,
            @Schema(requiredMode = REQUIRED) boolean passwordChangeRequired,
            @Schema(requiredMode = REQUIRED) LocalDateTime createdAt) {
    }
}
