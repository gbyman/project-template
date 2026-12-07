package com.project.template.auth;

import java.time.LocalDateTime;

import com.project.template.common.util.DateTimeUtils;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Refresh Token. 원문은 cookie 로만 전달하고 DB 에는 SHA-256 해시만 저장한다. */
@Getter
@Entity
@Table(name = "refresh_token")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public RefreshToken(Long userId, String tokenHash, LocalDateTime expiresAt) {
        this.userId = userId;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
        this.createdAt = DateTimeUtils.now();
    }

    public boolean isExpired() {
        return DateTimeUtils.now().isAfter(expiresAt);
    }

    /**
     * 회전(rotation) - 바로 지우지 않고 grace 동안만 더 쓸 수 있게 만료를 앞당긴다.
     * 여러 탭이 같은 cookie 로 동시에 refresh 해도 뒤에 온 요청이 실패하지 않는다. 만료 후에는 정리 스케줄러가 지운다.
     */
    public void rotate(LocalDateTime graceUntil) {
        if (graceUntil.isBefore(expiresAt)) {
            this.expiresAt = graceUntil;
        }
    }
}
