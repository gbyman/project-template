package com.project.template.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.config.properties.AppProperties;
import com.project.template.security.JwtTokenProvider;
import com.project.template.user.User;
import com.project.template.user.UserRepository;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 로그인 응답 시간으로 계정 존재 여부가 드러나지 않아야 한다 (없는 아이디도 bcrypt 비교 1회) */
class AuthServiceTest {

    private static final String DUMMY_HASH = "{bcrypt}dummy";

    private final UserRepository userRepository = mock(UserRepository.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);

    private AuthService authService() {
        when(passwordEncoder.encode(anyString())).thenReturn(DUMMY_HASH);
        return new AuthService(userRepository, mock(RefreshTokenRepository.class), passwordEncoder,
                mock(JwtTokenProvider.class), mock(AppProperties.class));
    }

    @Test
    void unknownLoginId_stillComparesPassword_andAnswersInvalidCredentials() {
        AuthService service = authService();
        when(userRepository.findByLoginId("nobody")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login("nobody", "guess-1234"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_CREDENTIALS));
        verify(passwordEncoder).matches("guess-1234", DUMMY_HASH);
    }

    /**
     * 동시에 보낸 여러 로그인 중 하나가 맞는 비밀번호여도, 그 사이 다른 요청의 실패로 잠겼다면 거부한다.
     * 처음 읽은 사용자 정보(잠기기 전)가 아니라 성공 처리 시점의 DB 상태로 판단해야 한다.
     */
    @Test
    void correctPasswordIsRejectedWhenAccountWasLockedConcurrently() {
        AuthService service = authService();
        User user = new User("racer", "{bcrypt}real", "테스트", null, UserRole.USER);
        when(userRepository.findByLoginId("racer")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches(eq("right-1234"), eq("{bcrypt}real"))).thenReturn(true);
        when(userRepository.clearLoginFailuresUnlessLocked(any(), any())).thenReturn(0);   // 그 사이 잠김

        assertThatThrownBy(() -> service.login("racer", "right-1234"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_CREDENTIALS));
    }
}
