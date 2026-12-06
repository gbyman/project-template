package com.project.template.user;

import static com.project.template.common.api.ApiResponse.ok;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.project.template.common.api.ApiResponse;
import com.project.template.common.api.PageQuery;
import com.project.template.common.api.PageResponse;
import com.project.template.common.audit.AuditActions;
import com.project.template.common.audit.AuditContext;
import com.project.template.common.audit.AuditLog;
import com.project.template.common.util.DateTimeUtils;
import com.project.template.user.dto.UserAdminDtos.PasswordResetRequest;
import com.project.template.user.dto.UserAdminDtos.RoleChangeRequest;
import com.project.template.user.dto.UserAdminDtos.UserCreateRequest;
import com.project.template.user.dto.UserAdminDtos.UserRow;
import com.project.template.user.dto.UserAdminDtos.UserSearchCondition;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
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

    private static final String TARGET_USER = "USER";
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final UserAdminService userAdminService;

    @Operation(summary = "사용자 목록 (아이디·이름 검색, 역할·사용 여부 필터, 서버 페이징)")
    @AuditLog(action = AuditActions.PERSONAL_DATA_VIEW, targetType = TARGET_USER)
    @GetMapping
    public ApiResponse<PageResponse<UserRow>> search(@Valid @ModelAttribute UserSearchCondition cond,
                                                      @ModelAttribute PageQuery page) {
        PageResponse<UserRow> result = userAdminService.search(cond, page);
        // 화면에 이름·이메일이 보인 정보주체 = 이 페이지의 사용자
        AuditContext.targets(TARGET_USER, result.content().stream().map(UserRow::loginId).toList());
        return ok(result);
    }

    @Operation(summary = "사용자 목록 엑셀 (개인정보 다운로드)",
            description = "목록과 같은 검색 조건 기준 전체. X-Access-Reason 헤더(사유, UTF-8 percent-encoding) 필수 - 없으면 400. 전화번호 제외")
    @AuditLog(action = AuditActions.PERSONAL_DATA_DOWNLOAD, targetType = TARGET_USER, requireReason = true)
    @GetMapping("/excel")
    public void excel(@Valid @ModelAttribute UserSearchCondition cond, HttpServletResponse response) throws IOException {
        String filename = "사용자_" + DateTimeUtils.now().format(DateTimeUtils.DATE_TIME_COMPACT) + ".xlsx";
        response.setContentType(XLSX);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString());
        AuditContext.count(userAdminService.exportExcel(cond, response.getOutputStream()));
    }

    @Operation(summary = "사용자 등록", description = "첫 로그인 때 비밀번호 변경을 강제한다")
    @AuditLog(action = AuditActions.USER_CREATE, targetType = TARGET_USER)
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Long> create(@Valid @RequestBody UserCreateRequest request) {
        AuditContext.targets(TARGET_USER, List.of(request.loginId()));
        return ok(userAdminService.create(request));
    }

    @Operation(summary = "비밀번호 초기화", description = "변경 강제 + 잠금 해제 + 로그인 세션(refresh token) 폐기")
    @AuditLog(action = AuditActions.USER_PASSWORD_RESET, targetType = TARGET_USER, target = "loginId")
    @PostMapping("/{loginId}/reset-password")
    public ApiResponse<Void> resetPassword(@PathVariable String loginId,
                                           @Valid @RequestBody PasswordResetRequest request) {
        userAdminService.resetPassword(loginId, request.password());
        return ok();
    }

    @Operation(summary = "사용 중지", description = "로그인 세션(refresh token) 폐기. 자기 자신·마지막 관리자는 거부")
    @AuditLog(action = AuditActions.USER_DISABLE, targetType = TARGET_USER, target = "loginId")
    @PostMapping("/{loginId}/disable")
    public ApiResponse<Void> disable(@PathVariable String loginId) {
        userAdminService.disable(loginId);
        return ok();
    }

    @Operation(summary = "권한 변경", description = "로그인 세션(refresh token) 폐기 - 다시 로그인해야 반영. 자기 자신 강등은 거부")
    @AuditLog(action = AuditActions.USER_ROLE_CHANGE, targetType = TARGET_USER, target = "loginId")
    @PatchMapping("/{loginId}/role")
    public ApiResponse<Void> changeRole(@PathVariable String loginId, @Valid @RequestBody RoleChangeRequest request) {
        AuditContext.detail("role=" + request.role());
        userAdminService.changeRole(loginId, request.role());
        return ok();
    }

    @Operation(summary = "다시 사용")
    @AuditLog(action = AuditActions.USER_ENABLE, targetType = TARGET_USER, target = "loginId")
    @PostMapping("/{loginId}/enable")
    public ApiResponse<Void> enable(@PathVariable String loginId) {
        userAdminService.enable(loginId);
        return ok();
    }

    @Operation(summary = "로그인 잠금 해제", description = "연속 로그인 실패로 잠긴 계정을 즉시 해제하고 실패 횟수를 초기화")
    @AuditLog(action = AuditActions.USER_UNLOCK, targetType = TARGET_USER, target = "loginId")
    @PostMapping("/{loginId}/unlock")
    public ApiResponse<Void> unlock(@PathVariable String loginId) {
        userAdminService.unlock(loginId);
        return ok();
    }
}
