package com.project.template.auth;

import java.time.LocalDateTime;
import java.util.Optional;

import com.project.template.auth.dto.AuthDtos.TokenResult;
import com.project.template.auth.dto.AuthDtos.UserInfo;
import com.project.template.common.crypto.HashUtils;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.util.DateTimeUtils;
import com.project.template.common.util.Texts;
import com.project.template.config.properties.AppProperties;
import com.project.template.security.JwtTokenProvider.IssuedToken;
import com.project.template.security.JwtTokenProvider;
import com.project.template.security.SecurityMetrics;
import com.project.template.user.PasswordPolicy;
import com.project.template.user.User;
import com.project.template.user.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@Transactional(readOnly = true)
public class AuthService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final AppProperties.Jwt jwtProps;
    private final AppProperties.Login loginProps;
    private final SecurityMetrics securityMetrics;
    /** 없는 아이디도 bcrypt 비교를 한 번 해서 응답 시간으로 계정 존재 여부가 드러나지 않게 한다 */
    private final String dummyPasswordHash;

    public AuthService(UserRepository userRepository, RefreshTokenRepository refreshTokenRepository,
                       PasswordEncoder passwordEncoder, JwtTokenProvider jwtTokenProvider,
                       AppProperties properties) {
        this(userRepository, refreshTokenRepository, passwordEncoder, jwtTokenProvider, properties, SecurityMetrics.noop());
    }

    @Autowired
    public AuthService(UserRepository userRepository, RefreshTokenRepository refreshTokenRepository,
                       PasswordEncoder passwordEncoder, JwtTokenProvider jwtTokenProvider,
                       AppProperties properties, SecurityMetrics securityMetrics) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.jwtProps = properties.jwt();
        this.loginProps = properties.login();
        this.securityMetrics = securityMetrics;
        this.dummyPasswordHash = passwordEncoder.encode(HashUtils.randomToken(16));
    }

    /**
     * 로그인. 연속 실패 시 계정을 일시 잠근다 (app.login.max-failures / lock-duration).
     * 실패 횟수 기록은 예외를 던져도 커밋되어야 하므로 BusinessException 은 롤백하지 않는다.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public TokenResult login(String loginId, String rawPassword) {
        User user = userRepository.findByLoginId(loginId).orElse(null);
        if (user == null) {
            // 계정 존재 여부를 노출하지 않도록 같은 메시지 + 같은 비용(bcrypt 1회)
            passwordEncoder.matches(rawPassword, dummyPasswordHash);
            securityMetrics.recordLoginFailure("unknown_user");
            throw new BusinessException(CommonErrorCode.INVALID_CREDENTIALS);
        }
        LocalDateTime now = DateTimeUtils.now();
        if (user.isLocked(now)) {
            // 잠김도 없는 아이디·틀린 비밀번호와 같은 응답·같은 비용 - 다르면 잠김으로 계정 존재 여부가 드러난다
            passwordEncoder.matches(rawPassword, dummyPasswordHash);
            securityMetrics.recordLoginFailure("locked");
            log.warn("[Login] locked loginId={} until={}", loginId, user.getLockedUntil());
            throw new BusinessException(CommonErrorCode.INVALID_CREDENTIALS);
        }
        if (!matchesOrRecordFailure(user, rawPassword, now)) {
            securityMetrics.recordLoginFailure("invalid_password");
            log.warn("[Login] password mismatch loginId={}", loginId);
            throw new BusinessException(CommonErrorCode.INVALID_CREDENTIALS);
        }
        if (userRepository.clearLoginFailuresUnlessLocked(user.getId(), now) == 0) {
            // 같은 계정으로 동시에 보낸 다른 로그인의 실패로 방금 잠겼다 - 잠김과 같은 응답
            securityMetrics.recordLoginFailure("locked");
            log.warn("[Login] locked during concurrent attempts loginId={}", loginId);
            throw new BusinessException(CommonErrorCode.INVALID_CREDENTIALS);
        }
        if (!user.isEnabled()) {
            securityMetrics.recordLoginFailure("disabled");
            throw new BusinessException(CommonErrorCode.DISABLED_USER);
        }
        log.info("[Login] success loginId={}", loginId);
        return issueTokens(user);
    }

    /**
     * Refresh Token Rotation: 사용된 토큰은 app.jwt.refresh-reuse-grace 뒤에 폐기하고 새 토큰 발급.
     * grace 동안의 재사용은 동시 refresh(여러 탭·브라우저 복원)로 보고 허용한다.
     */
    @Transactional(noRollbackFor = BusinessException.class)   // 재사용 감지 시 폐기는 예외를 던져도 커밋
    public TokenResult refresh(String rawRefreshToken) {
        if (Texts.isBlank(rawRefreshToken)) {
            throw new BusinessException(CommonErrorCode.INVALID_REFRESH_TOKEN);
        }
        RefreshToken stored = refreshTokenRepository.findByTokenHash(HashUtils.sha256Hex(rawRefreshToken))
                .orElseThrow(() -> new BusinessException(CommonErrorCode.INVALID_REFRESH_TOKEN));
        if (stored.isExpired()) {
            throw new BusinessException(CommonErrorCode.INVALID_REFRESH_TOKEN);   // 만료 토큰은 정리 스케줄러가 삭제
        }
        LocalDateTime now = DateTimeUtils.now();
        if (stored.isReusedAfter(now, jwtProps.refreshReuseGrace())) {
            // 다른 쪽이 이미 이 토큰으로 갱신했다 - 어느 쪽이 탈취자인지 모르므로 그 사용자의 세션을 모두 끊는다
            refreshTokenRepository.deleteAllByUserId(stored.getUserId());
            userRepository.findById(stored.getUserId()).ifPresent(User::endAllSessions);
            securityMetrics.recordRefreshReuseDetected();
            log.warn("[Auth] rotated refresh token reused after grace - all sessions revoked userId={}", stored.getUserId());
            throw new BusinessException(CommonErrorCode.INVALID_REFRESH_TOKEN);
        }
        stored.rotate(now);
        User user = userRepository.findById(stored.getUserId())
                .filter(User::isEnabled)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.INVALID_REFRESH_TOKEN));
        return issueTokens(user);
    }

    /** @return 토큰 주인의 아이디 (감사 기록용, 토큰이 없거나 모르는 토큰이면 empty) */
    @Transactional
    public Optional<String> logout(String rawRefreshToken) {
        if (Texts.isBlank(rawRefreshToken)) {
            return Optional.empty();
        }
        String tokenHash = HashUtils.sha256Hex(rawRefreshToken);
        Optional<String> owner = refreshTokenRepository.findOwnerLoginId(tokenHash);
        refreshTokenRepository.deleteByTokenHash(tokenHash);
        return owner;
    }

    public UserInfo me(Long userId) {
        return userRepository.findById(userId).map(UserInfo::from)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
    }

    /**
     * 본인 비밀번호 변경. 성공 시 변경 강제 해제 + 그 사용자의 다른 refresh token 폐기 + 새 토큰 발급.
     * <ul>
     *   <li>사용 중지된 사용자는 거부 - 남은 access token 으로 새 토큰을 계속 받는 것을 막는다</li>
     *   <li>현재 비밀번호 확인 실패는 로그인 실패 횟수에 넣는다 - 세션을 가진 공격자의 무한 추측 방지 (같은 잠금 사용)</li>
     * </ul>
     * 실패 횟수 기록은 예외를 던져도 커밋되어야 하므로 BusinessException 은 롤백하지 않는다 (변경은 모든 검사 뒤에만 일어난다).
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public TokenResult changePassword(Long userId, String currentPassword, String newPassword) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
        if (!user.isEnabled()) {
            throw new BusinessException(CommonErrorCode.DISABLED_USER);
        }
        LocalDateTime now = DateTimeUtils.now();
        if (user.isLocked(now)) {
            throw new BusinessException(CommonErrorCode.LOGIN_LOCKED);
        }
        if (!matchesOrRecordFailure(user, currentPassword, now)) {
            log.warn("[User] password change: current password mismatch loginId={}", user.getLoginId());
            throw new BusinessException(CommonErrorCode.INVALID_CURRENT_PASSWORD, "currentPassword",
                    CommonErrorCode.INVALID_CURRENT_PASSWORD.message());
        }
        PasswordPolicy.require(newPassword, user.getLoginId(), "newPassword");
        if (passwordEncoder.matches(newPassword, user.getPassword())) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT, "newPassword",
                    PasswordPolicy.SAME_AS_CURRENT_MESSAGE);
        }
        user.changeOwnPassword(passwordEncoder.encode(newPassword));
        refreshTokenRepository.deleteAllByUserId(user.getId());
        log.info("[User] password changed loginId={}", user.getLoginId());
        return issueTokens(user);
    }

    /** 만료된 refresh token 정리 (RefreshTokenCleanupScheduler 에서 호출) */
    @Transactional
    public int deleteExpiredRefreshTokens() {
        return refreshTokenRepository.deleteExpired(DateTimeUtils.now());
    }

    /** 비밀번호가 틀리면 로그인 실패 횟수를 올린다 (max-failures 에 닿으면 lock-duration 동안 잠금) */
    private boolean matchesOrRecordFailure(User user, String rawPassword, LocalDateTime now) {
        if (passwordEncoder.matches(rawPassword, user.getPassword())) {
            return true;
        }
        userRepository.recordLoginFailure(user.getId(), loginProps.maxFailures(), now.plus(loginProps.lockDuration()));
        return false;
    }

    private TokenResult issueTokens(User user) {
        IssuedToken access = jwtTokenProvider.createAccessToken(user);
        String rawRefresh = HashUtils.randomToken(32);
        refreshTokenRepository.save(new RefreshToken(user.getId(), HashUtils.sha256Hex(rawRefresh),
                DateTimeUtils.now().plus(jwtProps.refreshTokenTtl())));
        return new TokenResult(access.value(), access.expiresInSeconds(), rawRefresh, UserInfo.from(user));
    }
}
