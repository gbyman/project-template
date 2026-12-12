package com.project.template.security;

import java.time.Instant;
import java.util.List;

import com.project.template.config.properties.AppProperties;
import com.project.template.user.User;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/** Access Token(JWT) 발급 */
@Component
public class JwtTokenProvider {

    public static final String CLAIM_USER_ID = "uid";
    public static final String CLAIM_NAME = "name";
    public static final String CLAIM_ROLES = "roles";
    /** 세션 버전 (users.session_version) - 다르면 SessionVersionValidator 가 거부 */
    public static final String CLAIM_SESSION_VERSION = "sv";
    /** 비밀번호 변경 필요 (true 일 때만 넣는다) → PasswordChangeRequiredFilter 가 허용 API 외 403 A103 */
    public static final String CLAIM_PASSWORD_CHANGE_REQUIRED = "pwc";

    private final JwtEncoder jwtEncoder;
    private final AppProperties.Jwt props;

    public JwtTokenProvider(JwtEncoder jwtEncoder, AppProperties properties) {
        this.jwtEncoder = jwtEncoder;
        this.props = properties.jwt();
    }

    public IssuedToken createAccessToken(User user) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(props.accessTokenTtl());
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(props.issuer())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .subject(user.getLoginId())
                .claim(CLAIM_USER_ID, user.getId())
                .claim(CLAIM_NAME, user.getName())
                .claim(CLAIM_ROLES, List.of(user.getRole().name()))
                .claim(CLAIM_SESSION_VERSION, user.getSessionVersion());
        if (user.isPasswordChangeRequired()) {
            claims.claim(CLAIM_PASSWORD_CHANGE_REQUIRED, true);
        }
        // HS256 헤더를 명시해야 한다 (미지정 시 RS256 으로 시도해 실패)
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
        return new IssuedToken(token, props.accessTokenTtl().toSeconds());
    }

    public record IssuedToken(String value, long expiresInSeconds) {
    }
}
