package com.project.template.security;

import java.util.Optional;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * 현재 로그인 사용자 조회.
 * <pre>
 * Long userId = SecurityUtils.currentUserId().orElseThrow();
 * </pre>
 * ⚠ Spring Security 7.1+ 부터 JwtAuthenticationToken 의 principal 은 {@code Jwt} 가 아니라
 * {@code OAuth2AuthenticatedPrincipal} 이다. 따라서 {@code @AuthenticationPrincipal Jwt jwt} 는 동작하지 않으며,
 * 원본 토큰이 필요하면 이 클래스처럼 {@code JwtAuthenticationToken#getToken()} 을 사용한다.
 */
public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static Optional<String> currentLoginId() {
        return currentJwt().map(Jwt::getSubject);
    }

    public static Optional<Long> currentUserId() {
        return currentJwt().map(jwt -> {
            Object uid = jwt.getClaims().get(JwtTokenProvider.CLAIM_USER_ID);
            return uid instanceof Number n ? n.longValue() : null;
        });
    }

    /** 현재 사용자의 역할 (ROLE_ 접두어 제외, 첫 번째) */
    public static Optional<String> currentRole() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return Optional.empty();
        }
        return auth.getAuthorities().stream()
                .map(a -> a.getAuthority())
                .filter(a -> a != null && a.startsWith("ROLE_"))
                .map(a -> a.substring("ROLE_".length()))
                .findFirst();
    }

    public static boolean hasRole(String role) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> ("ROLE_" + role).equals(a.getAuthority()));
    }

    private static Optional<Jwt> currentJwt() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken token) {
            return Optional.of(token.getToken());
        }
        return Optional.empty();
    }
}
