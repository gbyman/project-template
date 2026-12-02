package com.fde.template.user;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByLoginId(String loginId);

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
}
