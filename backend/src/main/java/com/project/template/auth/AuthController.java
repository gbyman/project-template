package com.project.template.auth;

import static com.project.template.common.api.ApiResponse.ok;

import java.time.Duration;
import java.util.List;

import com.project.template.auth.dto.AuthDtos.LoginRequest;
import com.project.template.auth.dto.AuthDtos.PasswordChangeRequest;
import com.project.template.auth.dto.AuthDtos.TokenResponse;
import com.project.template.auth.dto.AuthDtos.TokenResult;
import com.project.template.auth.dto.AuthDtos.UserInfo;
import com.project.template.common.api.ApiResponse;
import com.project.template.common.audit.AuditActions;
import com.project.template.common.audit.AuditContext;
import com.project.template.common.audit.AuditLog;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.config.properties.AppProperties;
import com.project.template.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Auth", description = "로그인 / 토큰 재발급 / 로그아웃")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    static final String REFRESH_COOKIE = "refresh_token";
    private static final String REFRESH_COOKIE_PATH = "/api/auth";

    private final AuthService authService;
    private final AppProperties.Jwt jwtProps;

    public AuthController(AuthService authService, AppProperties properties) {
        this.authService = authService;
        this.jwtProps = properties.jwt();
    }

    @Operation(summary = "로그인", description = "access token 은 바디, refresh token 은 HttpOnly cookie 로 발급")
    @AuditLog(action = AuditActions.LOGIN)
    @PostMapping("/login")
    public ApiResponse<TokenResponse> login(@Valid @RequestBody LoginRequest request, HttpServletResponse response) {
        AuditContext.actor(request.loginId());   // 실패해도 입력한 아이디로 남긴다
        TokenResult result = authService.login(request.loginId(), request.password());
        AuditContext.actor(result.user().id(), result.user().loginId(), result.user().role());
        setRefreshCookie(response, result.refreshToken(), jwtProps.refreshTokenTtl());
        return ok(result.toResponse());
    }

    @Operation(summary = "access token 재발급 (refresh token cookie 사용, rotation)")
    @PostMapping("/refresh")
    public ApiResponse<TokenResponse> refresh(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken,
            HttpServletResponse response) {
        try {
            TokenResult result = authService.refresh(refreshToken);
            setRefreshCookie(response, result.refreshToken(), jwtProps.refreshTokenTtl());
            return ok(result.toResponse());
        } catch (BusinessException e) {
            setRefreshCookie(response, "", Duration.ZERO);   // 무효 cookie 제거
            throw e;
        }
    }

    @Operation(summary = "로그아웃")
    @AuditLog(action = AuditActions.LOGOUT)
    @PostMapping("/logout")
    public ApiResponse<Void> logout(@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken,
                                    HttpServletResponse response) {
        authService.logout(refreshToken).ifPresent(AuditContext::actor);
        setRefreshCookie(response, "", Duration.ZERO);
        return ok();
    }

    @Operation(summary = "내 정보")
    @GetMapping("/me")
    public ApiResponse<UserInfo> me() {
        Long userId = SecurityUtils.currentUserId()
                .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
        return ok(authService.me(userId));
    }

    @Operation(summary = "내 비밀번호 변경",
            description = "성공 시 변경 강제 해제, 다른 세션의 refresh token 폐기, 새 토큰 발급 (로그인 응답과 같은 형태)")
    @AuditLog(action = AuditActions.PASSWORD_CHANGE)
    @PostMapping("/password")
    public ApiResponse<TokenResponse> changePassword(@Valid @RequestBody PasswordChangeRequest request,
                                                     HttpServletResponse response) {
        Long userId = SecurityUtils.currentUserId()
                .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
        SecurityUtils.currentLoginId().ifPresent(loginId -> AuditContext.targets("USER", List.of(loginId)));
        TokenResult result = authService.changePassword(userId, request.currentPassword(), request.newPassword());
        setRefreshCookie(response, result.refreshToken(), jwtProps.refreshTokenTtl());
        return ok(result.toResponse());
    }

    private void setRefreshCookie(HttpServletResponse response, String value, Duration maxAge) {
        ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(jwtProps.cookieSecure())
                .sameSite("Strict")
                .path(REFRESH_COOKIE_PATH)
                .maxAge(maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
