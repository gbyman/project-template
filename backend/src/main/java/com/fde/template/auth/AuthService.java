package com.fde.template.auth;

import java.time.LocalDateTime;

import com.fde.template.auth.dto.AuthDtos.TokenResult;
import com.fde.template.auth.dto.AuthDtos.UserInfo;
import com.fde.template.common.crypto.HashUtils;
import com.fde.template.common.exception.BusinessException;
import com.fde.template.common.exception.CommonErrorCode;
import com.fde.template.config.properties.AppProperties;
import com.fde.template.security.JwtTokenProvider;
import com.fde.template.security.JwtTokenProvider.IssuedToken;
import com.fde.template.user.User;
import com.fde.template.user.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
public class AuthService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final AppProperties.Jwt jwtProps;

    public AuthService(UserRepository userRepository, RefreshTokenRepository refreshTokenRepository,
                       PasswordEncoder passwordEncoder, JwtTokenProvider jwtTokenProvider,
                       AppProperties properties) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.jwtProps = properties.jwt();
    }

    @Transactional
    public TokenResult login(String loginId, String rawPassword) {
        User user = userRepository.findByLoginId(loginId)
                // 계정 존재 여부를 노출하지 않도록 동일한 메시지
                .orElseThrow(() -> new BusinessException(CommonErrorCode.INVALID_CREDENTIALS));
        if (!passwordEncoder.matches(rawPassword, user.getPassword())) {
            log.warn("[Login] password mismatch loginId={}", loginId);
            throw new BusinessException(CommonErrorCode.INVALID_CREDENTIALS);
        }
        if (!user.isEnabled()) {
            throw new BusinessException(CommonErrorCode.DISABLED_USER);
        }
        log.info("[Login] success loginId={}", loginId);
        return issueTokens(user);
    }

    /** Refresh Token Rotation: 사용된 토큰은 즉시 폐기하고 새 토큰 발급 */
    @Transactional
    public TokenResult refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new BusinessException(CommonErrorCode.INVALID_REFRESH_TOKEN);
        }
        RefreshToken stored = refreshTokenRepository.findByTokenHash(HashUtils.sha256Hex(rawRefreshToken))
                .orElseThrow(() -> new BusinessException(CommonErrorCode.INVALID_REFRESH_TOKEN));
        if (stored.isExpired()) {
            throw new BusinessException(CommonErrorCode.INVALID_REFRESH_TOKEN);   // 만료 토큰은 정리 스케줄러가 삭제
        }
        refreshTokenRepository.delete(stored);
        User user = userRepository.findById(stored.getUserId())
                .filter(User::isEnabled)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.INVALID_REFRESH_TOKEN));
        return issueTokens(user);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            refreshTokenRepository.deleteByTokenHash(HashUtils.sha256Hex(rawRefreshToken));
        }
    }

    @Transactional(readOnly = true)
    public UserInfo me(Long userId) {
        return userRepository.findById(userId).map(UserInfo::from)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
    }

    /** 만료된 refresh token 정리 (RefreshTokenCleanupScheduler 에서 호출) */
    @Transactional
    public int deleteExpiredRefreshTokens() {
        return refreshTokenRepository.deleteExpired(LocalDateTime.now());
    }

    private TokenResult issueTokens(User user) {
        IssuedToken access = jwtTokenProvider.createAccessToken(user);
        String rawRefresh = HashUtils.randomToken(32);
        refreshTokenRepository.save(new RefreshToken(user.getId(), HashUtils.sha256Hex(rawRefresh),
                LocalDateTime.now().plus(jwtProps.refreshTokenTtl())));
        return new TokenResult(access.value(), access.expiresInSeconds(), rawRefresh, UserInfo.from(user));
    }
}
