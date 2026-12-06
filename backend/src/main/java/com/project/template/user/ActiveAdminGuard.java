package com.project.template.user;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자 변경 작업(사용자 변경·권한 변경·배치 실행/정리) 전에 요청자가 DB 에서도 사용 가능한 ADMIN 인지 확인한다.
 * 토큰의 역할만 믿으면 강등·사용 중지된 관리자가 남은 access token(최대 TTL)으로 계속 변경할 수 있다.
 * 조회 API 에는 쓰지 않는다 (일반 요청에 DB 조회를 더하지 않는다).
 */
@Component
@RequiredArgsConstructor
public class ActiveAdminGuard {

    private final UserRepository userRepository;

    /** 사용 가능한 ADMIN 이면 그 사용자, 아니면 403 A100 (로그인 정보 없으면 401) */
    @Transactional(readOnly = true)
    public User require() {
        Long userId = SecurityUtils.currentUserId()
                .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
        return userRepository.findById(userId)
                .filter(u -> u.isEnabled() && u.getRole() == UserRole.ADMIN)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.FORBIDDEN));
    }
}
