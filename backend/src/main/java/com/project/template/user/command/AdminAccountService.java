package com.project.template.user.command;

import com.project.template.auth.RefreshTokenRepository;
import com.project.template.user.User;
import com.project.template.user.UserRepository;
import com.project.template.user.UserRole;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 명령 모드의 DB 작업 - 최초 관리자 생성 / 관리자 비밀번호 복구. 입력 형식 검사는 {@link AdminCommandLauncher} 가 먼저 한다.
 * 서버에 접속한 운영자가 정한 비밀번호이므로 변경 강제를 걸지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminAccountService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;

    /** 사용 가능한 ADMIN 이 하나도 없을 때만 생성 */
    @Transactional
    public void createFirstAdmin(String loginId, String name, String rawPassword) {
        if (userRepository.existsByRoleAndEnabledTrue(UserRole.ADMIN)) {
            throw new AdminCommandException(
                    "이미 사용 가능한 관리자가 있습니다. 비밀번호를 잊었다면 reset-admin-password 를 사용하세요.");
        }
        if (userRepository.existsByLoginIdIgnoreCase(loginId)) {
            throw new AdminCommandException("이미 사용 중인 아이디입니다: " + loginId);
        }
        userRepository.save(new User(loginId, passwordEncoder.encode(rawPassword), name, null, UserRole.ADMIN));
        log.info("[User] admin created loginId={} by=command", loginId);
    }

    /** ADMIN 계정 복구: 비밀번호 + 사용 재개 + 잠금 해제 + refresh token 폐기 */
    @Transactional
    public void resetAdminPassword(String loginId, String rawPassword) {
        User user = userRepository.findByLoginId(loginId)
                .orElseThrow(() -> new AdminCommandException("없는 아이디입니다: " + loginId));
        if (user.getRole() != UserRole.ADMIN) {
            throw new AdminCommandException("관리자(ADMIN) 계정이 아닙니다: " + loginId);
        }
        user.recoverAdmin(passwordEncoder.encode(rawPassword));
        refreshTokenRepository.deleteAllByUserId(user.getId());
        log.info("[User] admin password reset loginId={} by=command", loginId);
    }
}
