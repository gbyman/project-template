package com.fde.template.user;

import com.fde.template.common.exception.BusinessException;
import com.fde.template.common.exception.CommonErrorCode;
import com.fde.template.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 관리자용 사용자 관리 (호출 권한은 SecurityConfig 의 /api/admin/** = ADMIN) */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserAdminService {

    private final UserRepository userRepository;

    /** 로그인 잠금 해제 + 실패 횟수 초기화 */
    @Transactional
    public void unlock(String loginId) {
        User user = userRepository.findByLoginId(loginId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
        user.clearLoginFailures();
        log.info("[User] unlocked loginId={} by={}", loginId, SecurityUtils.currentLoginId().orElse("unknown"));
    }
}
