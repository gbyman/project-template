package com.project.template.user;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByLoginId(String loginId);

    /** 아이디 중복 확인 - 대소문자만 다른 아이디도 중복 (uk_users_login_id_lower) */
    boolean existsByLoginIdIgnoreCase(String loginId);

    boolean existsByRoleAndEnabledTrue(UserRole role);

    /**
     * 사용 가능한 관리자 전원을 행 잠금(SELECT ... FOR UPDATE)으로 읽는다.
     * 관리자 둘이 서로를 동시에 사용 중지해 아무도 남지 않는 경우를 막는다 (사용 중지는 이 잠금을 먼저 잡는다).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.role = com.project.template.user.UserRole.ADMIN and u.enabled = true")
    List<User> findEnabledAdminsForUpdate();

    /**
     * 로그인 실패 1회 기록. maxFailures 에 도달하면 lockUntil 까지 잠그고 횟수는 0 으로 되돌린다.
     * 동시에 여러 실패 요청이 와도 횟수가 누락되지 않도록 읽고-쓰기 대신 원자적 UPDATE 로 처리한다.
     */
    @Modifying
    @Query("""
            update User u
               set u.lockedUntil = case when u.failedLoginCount + 1 >= :maxFailures then :lockUntil else u.lockedUntil end,
                   u.failedLoginCount = case when u.failedLoginCount + 1 >= :maxFailures then 0 else u.failedLoginCount + 1 end
             where u.id = :id
            """)
    void recordLoginFailure(@Param("id") Long id, @Param("maxFailures") int maxFailures,
                            @Param("lockUntil") LocalDateTime lockUntil);

    /**
     * 로그인 성공 처리 - 지금 잠겨 있지 않을 때만 실패 기록을 지운다. @return 0 이면 그 사이 잠겼다 (로그인 거부)
     * <p>동시에 보낸 로그인들이 잠기기 전 상태를 읽고 비밀번호를 비교하므로, 성공 판단은 이 원자적 UPDATE 로 한다.
     */
    @Modifying
    @Query("""
            update User u
               set u.failedLoginCount = 0, u.lockedUntil = null
             where u.id = :id
               and (u.lockedUntil is null or u.lockedUntil <= :now)
            """)
    int clearLoginFailuresUnlessLocked(@Param("id") Long id, @Param("now") LocalDateTime now);

    /** access token 검증용 - 사용 여부와 세션 버전만 (매 요청 PK 조회) */
    @Query("select u.enabled as enabled, u.sessionVersion as sessionVersion from User u where u.id = :id")
    Optional<SessionState> findSessionState(@Param("id") Long id);

    interface SessionState {
        boolean isEnabled();

        int getSessionVersion();
    }
}
