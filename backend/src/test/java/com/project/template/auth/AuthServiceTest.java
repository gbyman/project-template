package com.project.template.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.config.properties.AppProperties;
import com.project.template.security.JwtTokenProvider;
import com.project.template.user.UserRepository;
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
}
