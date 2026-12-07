package com.project.template.security;

import java.io.IOException;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * 비밀번호 변경 강제. access token 에 {@code pwc: true} 가 있으면 허용 목록(내 정보 + 비밀번호 변경)
 * 밖의 요청을 403 A103 으로 막는다 (공개 API 는 토큰을 읽지 않으므로 대상이 아니다). 프론트 우회(직접 호출)도 여기서 막힌다.
 * 요청마다 DB 를 보지 않고 토큰만 본다 → 변경 후 새로 발급된 토큰에는 claim 이 없다.
 * 응답은 GlobalExceptionHandler 가 만든다. 화면 흐름 제어라 접근 거부 감사 로그(ACCESS_DENIED)에는 남기지 않는다.
 */
public class PasswordChangeRequiredFilter extends OncePerRequestFilter {

    private final HandlerExceptionResolver resolver;
    private final RequestMatcher allowed;

    public PasswordChangeRequiredFilter(HandlerExceptionResolver resolver, RequestMatcher allowed) {
        this.resolver = resolver;
        this.allowed = allowed;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (passwordChangeRequired() && !allowed.matches(request)) {
            resolver.resolveException(request, response, null,
                    new BusinessException(CommonErrorCode.PASSWORD_CHANGE_REQUIRED));
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean passwordChangeRequired() {
        return SecurityUtils.currentJwt()
                .map(jwt -> jwt.getClaimAsBoolean(JwtTokenProvider.CLAIM_PASSWORD_CHANGE_REQUIRED))
                .orElse(false);
    }
}
