package com.fde.template.user;

import java.time.LocalDateTime;

import com.fde.template.common.crypto.EncryptedStringConverter;
import com.fde.template.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "users")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "login_id", nullable = false, unique = true, length = 50)
    private String loginId;

    /** {bcrypt}$2a$... (DelegatingPasswordEncoder 포맷) */
    @Column(nullable = false, length = 200)
    private String password;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(length = 100)
    private String email;

    /** 개인정보 컬럼 암호화 예시 (AES-256-GCM) */
    @Convert(converter = EncryptedStringConverter.class)
    @Column(length = 255)
    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserRole role;

    @Column(nullable = false)
    private boolean enabled;

    /** 연속 로그인 실패 횟수. 증가는 동시성 때문에 {@link UserRepository#recordLoginFailure} (원자적 UPDATE) 로 한다 */
    @Column(name = "failed_login_count", nullable = false)
    private int failedLoginCount;

    @Column(name = "locked_until")
    private LocalDateTime lockedUntil;

    public User(String loginId, String encodedPassword, String name, String email, String phone, UserRole role) {
        this.loginId = loginId;
        this.password = encodedPassword;
        this.name = name;
        this.email = email;
        this.phone = phone;
        this.role = role;
        this.enabled = true;
    }

    public void changePassword(String encodedPassword) {
        this.password = encodedPassword;
    }

    public boolean isLocked(LocalDateTime now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    /** 로그인 성공 시 실패 이력 초기화 (변경이 있을 때만 UPDATE 가 나가도록) */
    public void clearLoginFailures() {
        if (failedLoginCount != 0 || lockedUntil != null) {
            this.failedLoginCount = 0;
            this.lockedUntil = null;
        }
    }

    public void disable() {
        this.enabled = false;
    }
}
