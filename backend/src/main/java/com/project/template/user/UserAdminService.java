package com.project.template.user;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.project.template.auth.RefreshTokenRepository;
import com.project.template.common.api.PageQuery;
import com.project.template.common.api.PageResponse;
import com.project.template.common.audit.AuditContext;
import com.project.template.common.excel.ExcelColumn;
import com.project.template.common.excel.ExcelExporter;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.util.DateTimeUtils;
import com.project.template.security.ActiveAdminGuard;
import com.project.template.security.SecurityUtils;
import com.project.template.user.dto.UserAdminDtos.UserCreateRequest;
import com.project.template.user.dto.UserAdminDtos.UserRow;
import com.project.template.user.dto.UserAdminDtos.UserSearchCondition;
import com.project.template.user.mapper.UserQueryMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자용 사용자 관리 (호출 권한은 SecurityConfig 의 /api/admin/** = ADMIN).
 * <p>
 * 변경 메서드는 요청자를 DB 에서 다시 읽어 사용 가능한 ADMIN 인지 확인한다 - 사용 중지된 관리자가 남은 access token
 * (최대 TTL)으로 관리자를 새로 만들거나 다른 관리자를 사용 중지하는 것을 막는다. 일반 요청에는 DB 조회를 더하지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserAdminService {

    /** 정렬 허용 컬럼 (whitelist) */
    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "loginId", "u.login_id",
            "name", "u.name",
            "createdAt", "u.created_at");

    /** 엑셀 열 */
    private static final List<ExcelColumn<UserRow>> EXCEL_COLUMNS = List.of(
            ExcelColumn.of("아이디", UserRow::loginId, 20),
            ExcelColumn.of("이름", UserRow::name, 15),
            ExcelColumn.of("이메일", UserRow::email, 30),
            ExcelColumn.of("역할", UserRow::role, 10),
            ExcelColumn.of("상태", row -> row.enabled() ? "사용" : "중지", 10),
            ExcelColumn.of("등록일시", UserRow::createdAt, 20));

    private final UserRepository userRepository;
    private final UserQueryMapper userQueryMapper;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final ActiveAdminGuard activeAdminGuard;

    public PageResponse<UserRow> search(UserSearchCondition cond, PageQuery page) {
        activeAdminGuard.require();   // 개인정보 조회 - 강등·사용 중지된 관리자의 남은 토큰 거부
        String sortKey = page.safeSort(SORT_COLUMNS.keySet(), "createdAt");
        List<UserRow> rows = userQueryMapper.search(cond, SORT_COLUMNS.get(sortKey), page.asc(), DateTimeUtils.now(),
                page.offset(), page.size());
        return PageResponse.of(rows, page, () -> userQueryMapper.count(cond));
    }

    /** 엑셀 다운로드 결과 - 행 수와 감사 대상 아이디 (앞 {@link AuditContext#MAX_TARGETS}개 + 넘쳤는지 알 1개) */
    public record ExcelExport(int count, List<String> targetLoginIds) {
    }

    /** 엑셀 다운로드 (검색 조건 기준 전체, 스트리밍) - 누구의 개인정보를 내려받았는지 감사 기록에 남기도록 아이디를 모은다 */
    public ExcelExport exportExcel(UserSearchCondition cond, OutputStream out) {
        activeAdminGuard.require();   // 개인정보 다운로드
        List<String> targets = new ArrayList<>();
        int count = ExcelExporter.write(out, "사용자", EXCEL_COLUMNS, userQueryMapper.streamForExcel(cond, DateTimeUtils.now()),
                row -> {
                    if (targets.size() <= AuditContext.MAX_TARGETS) {
                        targets.add(row.loginId());
                    }
                });
        return new ExcelExport(count, targets);
    }

    /** 등록 - 첫 로그인 때 비밀번호 변경 강제 */
    @Transactional
    public Long create(UserCreateRequest request) {
        User actor = activeAdminGuard.require();
        if (userRepository.existsByLoginIdIgnoreCase(request.loginId())) {
            throw duplicateLoginId();
        }
        PasswordPolicy.require(request.password(), request.loginId(), "password");
        User user = new User(request.loginId(), passwordEncoder.encode(request.password()), request.name(),
                request.email(), request.role());
        user.requirePasswordChange();
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw duplicateLoginId();   // 동시에 같은 아이디로 등록 → uk_users_login_id(_lower) (다른 unique 제약은 없다)
        }
        log.info("[User] created loginId={} role={} by={}", user.getLoginId(), user.getRole(), actor.getLoginId());
        return user.getId();
    }

    /** 비밀번호 초기화 - 변경 강제 + 잠금 해제 + 그 사용자의 refresh token 폐기 */
    @Transactional
    public void resetPassword(String loginId, String rawPassword) {
        User actor = activeAdminGuard.require();
        User user = find(loginId);
        PasswordPolicy.require(rawPassword, loginId, "password");
        user.resetPasswordByAdmin(passwordEncoder.encode(rawPassword));
        refreshTokenRepository.deleteAllByUserId(user.getId());
        log.info("[User] password reset loginId={} by={}", loginId, actor.getLoginId());
    }

    /**
     * 사용 중지 + refresh token 폐기. 자기 자신·마지막 사용 가능 관리자는 거부.
     * 사용 가능한 관리자 행을 먼저 잠가 동시에 서로를 사용 중지하는 경우에도 관리자가 남게 한다.
     */
    @Transactional
    public void disable(String loginId) {
        List<User> enabledAdmins = userRepository.findEnabledAdminsForUpdate();
        User actor = actorAmong(enabledAdmins);
        User user = find(loginId);
        boolean lastAdmin = user.getRole() == UserRole.ADMIN
                && enabledAdmins.stream().allMatch(a -> a.getId().equals(user.getId()));
        if (user.getId().equals(actor.getId()) || lastAdmin) {
            throw new BusinessException(UserErrorCode.CANNOT_DISABLE_ADMIN);
        }
        user.disable();
        refreshTokenRepository.deleteAllByUserId(user.getId());
        log.info("[User] disabled loginId={} by={}", loginId, actor.getLoginId());
    }

    /**
     * 권한 변경 + refresh token 폐기 (다음 로그인부터 새 역할). 같은 역할이면 아무것도 바꾸지 않는다.
     * 강등은 사용 중지와 같이 사용 가능한 관리자 행을 먼저 잠가, 관리자 둘이 동시에 서로를 강등해도 관리자가 남게 한다
     * (먼저 강등된 쪽은 잠금을 얻은 뒤 요청자 확인에서 403). 요청자는 늘 사용 가능한 관리자이므로 자기 강등만 막으면 마지막 관리자가 남는다.
     */
    @Transactional
    public void changeRole(String loginId, UserRole role) {
        boolean demotion = role != UserRole.ADMIN;
        User actor = demotion ? actorAmong(userRepository.findEnabledAdminsForUpdate()) : activeAdminGuard.require();
        User user = find(loginId);
        if (demotion && user.getId().equals(actor.getId())) {
            throw new BusinessException(UserErrorCode.CANNOT_DEMOTE_ADMIN);
        }
        UserRole before = user.getRole();
        if (before == role) {
            return;
        }
        user.changeRole(role);
        refreshTokenRepository.deleteAllByUserId(user.getId());
        log.info("[User] role changed loginId={} {}->{} by={}", loginId, before, role, actor.getLoginId());
    }

    @Transactional
    public void enable(String loginId) {
        User actor = activeAdminGuard.require();
        find(loginId).enable();
        log.info("[User] enabled loginId={} by={}", loginId, actor.getLoginId());
    }

    /** 로그인 잠금 해제 + 실패 횟수 초기화 */
    @Transactional
    public void unlock(String loginId) {
        User actor = activeAdminGuard.require();
        find(loginId).clearLoginFailures();
        log.info("[User] unlocked loginId={} by={}", loginId, actor.getLoginId());
    }

    private User find(String loginId) {
        return userRepository.findByLoginId(loginId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
    }

    /** 잠근 사용 가능 관리자 목록에서 요청자를 찾는다. 없으면(사용 중지·강등된 관리자) 403 */
    private static User actorAmong(List<User> enabledAdmins) {
        Long actorId = SecurityUtils.requireUserId();
        return enabledAdmins.stream().filter(a -> a.getId().equals(actorId)).findFirst()
                .orElseThrow(() -> new BusinessException(CommonErrorCode.FORBIDDEN));
    }

    private static BusinessException duplicateLoginId() {
        return new BusinessException(UserErrorCode.DUPLICATE_LOGIN_ID, "loginId", UserErrorCode.DUPLICATE_LOGIN_ID.message());
    }
}
