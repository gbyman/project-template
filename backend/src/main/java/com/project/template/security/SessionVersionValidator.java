package com.project.template.security;

import com.project.template.user.UserRepository;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * access token 의 세션 버전(sv)이 DB(users.session_version)와 같고 사용 중인 계정인지 확인한다.
 * 비밀번호 초기화·사용 중지·역할 변경·본인 비밀번호 변경 뒤에는 이미 발급된 토큰이 만료를 기다리지 않고 401 이 된다
 * (프론트는 refresh 로 새 토큰을 받거나, refresh token 도 폐기됐으면 로그인 화면으로 간다).
 * 매 요청 users PK 조회 1회. sv 가 없는 토큰(이 검사 도입 전 발급)은 0 으로 본다.
 */
public class SessionVersionValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error SESSION_ENDED =
            new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "session ended", null);

    private final UserRepository userRepository;

    public SessionVersionValidator(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        Number userId = jwt.getClaim(JwtTokenProvider.CLAIM_USER_ID);
        Number version = jwt.getClaim(JwtTokenProvider.CLAIM_SESSION_VERSION);
        int tokenVersion = version == null ? 0 : version.intValue();
        boolean valid = userId != null && userRepository.findSessionState(userId.longValue())
                .filter(state -> state.isEnabled() && state.getSessionVersion() == tokenVersion)
                .isPresent();
        return valid ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(SESSION_ENDED);
    }
}
