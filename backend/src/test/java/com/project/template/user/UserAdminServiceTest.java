package com.project.template.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.project.template.auth.RefreshTokenRepository;
import com.project.template.common.exception.BusinessException;
import com.project.template.user.dto.UserAdminDtos.UserCreateRequest;
import com.project.template.user.mapper.UserQueryMapper;
import com.project.template.security.ActiveAdminGuard;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 같은 아이디를 동시에 등록하면 중복 검사를 둘 다 통과한다 → unique 제약 위반도 중복 아이디 오류(필드)로 */
class UserAdminServiceTest {

    @Test
    void uniqueViolationOnSave_isReportedAsDuplicateLoginId() {
        UserRepository userRepository = mock(UserRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        ActiveAdminGuard guard = mock(ActiveAdminGuard.class);
        when(guard.require()).thenReturn(mock(User.class));
        when(passwordEncoder.encode(anyString())).thenReturn("{bcrypt}hash");
        when(userRepository.existsByLoginIdIgnoreCase("kim")).thenReturn(false);   // 다른 요청이 아직 커밋 전
        when(userRepository.saveAndFlush(any(User.class)))
                .thenThrow(new DataIntegrityViolationException("uk_users_login_id"));
        UserAdminService service = new UserAdminService(userRepository, mock(UserQueryMapper.class),
                mock(RefreshTokenRepository.class), passwordEncoder, guard);

        assertThatThrownBy(() -> service.create(new UserCreateRequest("kim", "김철수", null, UserRole.USER, "Valid-Pass-1234")))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(UserErrorCode.DUPLICATE_LOGIN_ID);
                    assertThat(e.getFieldErrors()).extracting(f -> f.field()).containsExactly("loginId");
                });
    }
}
