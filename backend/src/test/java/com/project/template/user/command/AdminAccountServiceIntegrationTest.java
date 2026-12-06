package com.project.template.user.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.UUID;

import com.project.template.IntegrationTestBase;
import com.project.template.auth.RefreshToken;
import com.project.template.auth.RefreshTokenRepository;
import com.project.template.user.User;
import com.project.template.user.UserRepository;
import com.project.template.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 명령 모드(create-admin / reset-admin-password)의 DB 검사·변경 */
class AdminAccountServiceIntegrationTest extends IntegrationTestBase {

    private static final String PASSWORD = "Admin1234!";

    @Autowired
    AdminAccountService service;

    @Autowired
    UserRepository userRepository;

    @Autowired
    RefreshTokenRepository refreshTokenRepository;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JdbcTemplate jdbcTemplate;

    /** 다른 테스트가 만든 관리자가 공유 DB 에 남아 있다 (그 테스트들은 매번 자기 관리자를 새로 만든다) */
    @BeforeEach
    void disableAllAdmins() {
        jdbcTemplate.update("UPDATE users SET enabled = false WHERE role = 'ADMIN'");
    }

    private static String uniqueId() {
        return "adm" + UUID.randomUUID().toString().substring(0, 8);
    }

    private User saveUser(String loginId, UserRole role) {
        return userRepository.save(new User(loginId, passwordEncoder.encode("Old12345678!"), "기존", null, null, role));
    }

    @Test
    void createsFirstAdminWithoutForcedChange() {
        String loginId = uniqueId();

        service.createFirstAdmin(loginId, "관리자", PASSWORD);

        User admin = userRepository.findByLoginId(loginId).orElseThrow();
        assertThat(admin.getRole()).isEqualTo(UserRole.ADMIN);
        assertThat(admin.isEnabled()).isTrue();
        assertThat(admin.isPasswordChangeRequired()).isFalse();
        assertThat(admin.getName()).isEqualTo("관리자");
        assertThat(passwordEncoder.matches(PASSWORD, admin.getPassword())).isTrue();
    }

    @Test
    void refusesWhenEnabledAdminExists() {
        service.createFirstAdmin(uniqueId(), "관리자", PASSWORD);
        String second = uniqueId();

        assertThatThrownBy(() -> service.createFirstAdmin(second, "관리자2", PASSWORD))
                .isInstanceOf(AdminCommandException.class)
                .hasMessage("이미 사용 가능한 관리자가 있습니다. 비밀번호를 잊었다면 reset-admin-password 를 사용하세요.");
        assertThat(userRepository.findByLoginId(second)).isEmpty();
    }

    @Test
    void refusesDuplicateLoginId() {
        String loginId = uniqueId();
        saveUser(loginId, UserRole.USER);

        assertThatThrownBy(() -> service.createFirstAdmin(loginId, "관리자", PASSWORD))
                .isInstanceOf(AdminCommandException.class)
                .hasMessage("이미 사용 중인 아이디입니다: " + loginId);
    }

    @Test
    void resetRecoversLockedDisabledForcedAdmin() {
        User admin = saveUser(uniqueId(), UserRole.ADMIN);
        admin.requirePasswordChange();
        admin.disable();
        userRepository.save(admin);
        jdbcTemplate.update("UPDATE users SET locked_until = ?, failed_login_count = 3 WHERE id = ?",
                LocalDateTime.now().plusMinutes(10), admin.getId());
        refreshTokenRepository.save(new RefreshToken(admin.getId(), "hash-" + admin.getLoginId(),
                LocalDateTime.now().plusDays(1)));

        service.resetAdminPassword(admin.getLoginId(), PASSWORD);

        User recovered = userRepository.findById(admin.getId()).orElseThrow();
        assertThat(recovered.isEnabled()).isTrue();
        assertThat(recovered.isLocked(LocalDateTime.now())).isFalse();
        assertThat(recovered.getFailedLoginCount()).isZero();
        assertThat(recovered.isPasswordChangeRequired()).isFalse();
        assertThat(passwordEncoder.matches(PASSWORD, recovered.getPassword())).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM refresh_token WHERE user_id = ?", Long.class,
                admin.getId())).isZero();
    }

    @Test
    void resetRefusesUserAccount() {
        User user = saveUser(uniqueId(), UserRole.USER);

        assertThatThrownBy(() -> service.resetAdminPassword(user.getLoginId(), PASSWORD))
                .isInstanceOf(AdminCommandException.class)
                .hasMessage("관리자(ADMIN) 계정이 아닙니다: " + user.getLoginId());
        assertThat(passwordEncoder.matches("Old12345678!",
                userRepository.findById(user.getId()).orElseThrow().getPassword())).isTrue();
    }

    @Test
    void resetRefusesUnknownLoginId() {
        assertThatThrownBy(() -> service.resetAdminPassword("no-such-admin", PASSWORD))
                .isInstanceOf(AdminCommandException.class)
                .hasMessage("없는 아이디입니다: no-such-admin");
    }
}
