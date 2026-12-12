package com.project.template.security;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.user.User;
import com.project.template.user.UserRepository;
import com.project.template.user.UserRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자 변경 작업(사용자 변경·권한 변경·배치 실행/정리)과 개인정보 조회(사용자 목록·엑셀, 감사 로그) 전에
 * 요청자가 DB 에서도 사용 가능한 ADMIN 인지 확인한다. 토큰의 역할만 믿으면 강등·사용 중지된 관리자가
 * 남은 access token(최대 TTL)으로 계속 변경하거나 개인정보를 받을 수 있다.
 * 개인정보가 없는 조회(배치 이력 등)에는 쓰지 않는다 (일반 요청에 DB 조회를 더하지 않는다).
 */
@Component
@RequiredArgsConstructor
public class ActiveAdminGuard {

    private final UserRepository userRepository;

    /** 사용 가능한 ADMIN 이면 그 사용자, 아니면 403 A100 (로그인 정보 없으면 401) */
    @Transactional(readOnly = true)
    public User require() {
        return userRepository.findById(SecurityUtils.requireUserId())
                .filter(u -> u.isEnabled() && u.getRole() == UserRole.ADMIN)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.FORBIDDEN));
    }
}
