package com.project.template.user;

import java.time.LocalDateTime;

import com.project.template.common.crypto.EncryptedStringConverter;
import com.project.template.common.entity.BaseTimeEntity;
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
import org.hibernate.annotations.DynamicUpdate;

@Getter
@Entity
@Table(name = "users")
// 바뀐 컬럼만 UPDATE - 본인 비밀번호 변경·로그인(bcrypt 수백 ms)이 처음 읽은 값으로 전체 컬럼을 다시 쓰면
// 그 사이 커밋된 관리자 사용 중지·역할 변경이 되돌아간다
@DynamicUpdate
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User extends BaseTimeEntity {

    /** 아이디 형식 - 관리자 등록 API 와 최초 관리자 명령이 같이 쓴다 */
    public static final String LOGIN_ID_REGEX = "^[A-Za-z0-9._-]{3,50}$";
    public static final String LOGIN_ID_MESSAGE = "아이디는 영문·숫자·._- 3~50자입니다.";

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

    /**
     * 세션 버전 - 이 값과 access token 의 sv claim 이 다르면 토큰을 거부한다 (SessionVersionValidator).
     * 계정 상태가 바뀌면 올려서 이미 발급된 access token(최대 TTL)을 바로 끊는다.
     */
    @Column(name = "session_version", nullable = false)
    private int sessionVersion;

    /** 관리자가 등록·초기화한 비밀번호 → 첫 로그인 때 변경 강제 (access token claim pwc) */
    @Column(name = "password_change_required", nullable = false)
    private boolean passwordChangeRequired;

    public User(String loginId, String encodedPassword, String name, String email, String phone, UserRole role) {
        this.loginId = loginId;
        this.password = encodedPassword;
        this.name = name;
        this.email = email;
        this.phone = phone;
        this.role = role;
        this.enabled = true;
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
        endSessions();
    }

    public void enable() {
        this.enabled = true;
    }

    public void changeRole(UserRole role) {
        if (this.role != role) {
            this.role = role;
            endSessions();   // 이전 역할이 든 토큰을 끊는다 (refresh 로 새 역할 토큰을 받는다)
        }
    }

    /** 이미 발급된 access token 을 모두 무효로 (refresh token 재사용 감지 등) */
    public void endAllSessions() {
        endSessions();
    }

    private void endSessions() {
        this.sessionVersion++;
    }

    /** 다음 로그인부터 비밀번호 변경을 강제 */
    public void requirePasswordChange() {
        this.passwordChangeRequired = true;
    }

    /** 관리자 초기화: 임시 비밀번호 + 변경 강제 + 잠금 해제 */
    public void resetPasswordByAdmin(String encodedPassword) {
        this.password = encodedPassword;
        this.passwordChangeRequired = true;
        clearLoginFailures();
        endSessions();
    }

    /** 본인 변경: 변경 강제 해제 + 그 전의 실패 이력 초기화 (현재 비밀번호를 틀린 횟수가 다음 로그인 잠금으로 이어지지 않게) */
    public void changeOwnPassword(String encodedPassword) {
        this.password = encodedPassword;
        this.passwordChangeRequired = false;
        clearLoginFailures();
        endSessions();   // 다른 기기의 access token 을 끊는다 - 이 요청은 새 버전으로 새 토큰을 받는다
    }

    /** 운영자 복구 명령(reset-admin-password): 비밀번호 + 사용 재개 + 잠금 해제, 변경 강제 없음 */
    public void recoverAdmin(String encodedPassword) {
        this.password = encodedPassword;
        this.passwordChangeRequired = false;
        this.enabled = true;
        clearLoginFailures();
        endSessions();
    }
}
