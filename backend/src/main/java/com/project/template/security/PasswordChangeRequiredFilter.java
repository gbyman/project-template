package com.project.template.security;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 비밀번호 변경 강제. access token 에 {@code pwc: true} 가 있으면 허용 목록(공개 API + 내 정보 + 비밀번호 변경)
 * 밖의 요청을 403 A103 으로 막는다. 프론트 우회(직접 호출)도 여기서 막힌다.
 * 요청마다 DB 를 보지 않고 토큰만 본다 → 변경 후 새로 발급된 토큰에는 claim 이 없다.
 */
public class PasswordChangeRequiredFilter extends OncePerRequestFilter {

    private final AccessDeniedHandler accessDeniedHandler;
    private final RequestMatcher allowed;

    public PasswordChangeRequiredFilter(AccessDeniedHandler accessDeniedHandler, RequestMatcher allowed) {
        this.accessDeniedHandler = accessDeniedHandler;
        this.allowed = allowed;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (passwordChangeRequired() && !allowed.matches(request)) {
            accessDeniedHandler.handle(request, response, new PasswordChangeRequiredException());
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean passwordChangeRequired() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof JwtAuthenticationToken token
                && Boolean.TRUE.equals(token.getToken().getClaimAsBoolean(JwtTokenProvider.CLAIM_PASSWORD_CHANGE_REQUIRED));
    }
}
