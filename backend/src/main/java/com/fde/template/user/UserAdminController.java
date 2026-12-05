package com.fde.template.user;

import static com.fde.template.common.api.ApiResponse.ok;

import com.fde.template.common.api.ApiResponse;
import com.fde.template.common.api.PageQuery;
import com.fde.template.common.api.PageResponse;
import com.fde.template.user.dto.UserAdminDtos.PasswordResetRequest;
import com.fde.template.user.dto.UserAdminDtos.RoleChangeRequest;
import com.fde.template.user.dto.UserAdminDtos.UserCreateRequest;
import com.fde.template.user.dto.UserAdminDtos.UserRow;
import com.fde.template.user.dto.UserAdminDtos.UserSearchCondition;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "User Admin", description = "관리자 - 사용자 관리")
@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
public class UserAdminController {

    private final UserAdminService userAdminService;

    @Operation(summary = "사용자 목록 (아이디·이름 검색, 역할·사용 여부 필터, 서버 페이징)")
    @GetMapping
    public ApiResponse<PageResponse<UserRow>> search(@Valid @ModelAttribute UserSearchCondition cond,
                                                      @ModelAttribute PageQuery page) {
        return ok(userAdminService.search(cond, page));
    }

    @Operation(summary = "사용자 등록", description = "첫 로그인 때 비밀번호 변경을 강제한다")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Long> create(@Valid @RequestBody UserCreateRequest request) {
        return ok(userAdminService.create(request));
    }

    @Operation(summary = "비밀번호 초기화", description = "변경 강제 + 잠금 해제 + 로그인 세션(refresh token) 폐기")
    @PostMapping("/{loginId}/reset-password")
    public ApiResponse<Void> resetPassword(@PathVariable String loginId,
                                           @Valid @RequestBody PasswordResetRequest request) {
        userAdminService.resetPassword(loginId, request.password());
        return ok();
    }

    @Operation(summary = "사용 중지", description = "로그인 세션(refresh token) 폐기. 자기 자신·마지막 관리자는 거부")
    @PostMapping("/{loginId}/disable")
    public ApiResponse<Void> disable(@PathVariable String loginId) {
        userAdminService.disable(loginId);
        return ok();
    }

    @Operation(summary = "권한 변경", description = "로그인 세션(refresh token) 폐기 - 다시 로그인해야 반영. 자기 자신 강등은 거부")
    @PatchMapping("/{loginId}/role")
    public ApiResponse<Void> changeRole(@PathVariable String loginId, @Valid @RequestBody RoleChangeRequest request) {
        userAdminService.changeRole(loginId, request.role());
        return ok();
    }

    @Operation(summary = "다시 사용")
    @PostMapping("/{loginId}/enable")
    public ApiResponse<Void> enable(@PathVariable String loginId) {
        userAdminService.enable(loginId);
        return ok();
    }

    @Operation(summary = "로그인 잠금 해제", description = "연속 로그인 실패로 잠긴 계정을 즉시 해제하고 실패 횟수를 초기화")
    @PostMapping("/{loginId}/unlock")
    public ApiResponse<Void> unlock(@PathVariable String loginId) {
        userAdminService.unlock(loginId);
        return ok();
    }
}
