package com.project.template.auth;

import java.time.Duration;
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

    /** 회전한 시각 (null = 아직 현재 토큰) */
    @Column(name = "rotated_at")
    private LocalDateTime rotatedAt;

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
     * 회전(rotation) - 지우지 않고 회전 시각만 남긴다. grace 동안은 다시 써도 된다
     * (여러 탭이 같은 cookie 로 동시에 refresh). 원래 만료까지 남겨 두어 그 뒤의 재사용을 알아챈다.
     */
    public void rotate(LocalDateTime now) {
        if (rotatedAt == null) {
            this.rotatedAt = now;
        }
    }

    /** 회전한 지 grace 가 지났는데 다시 쓰였다 = 다른 쪽이 먼저 갱신했다 (쿠키 탈취 의심) */
    public boolean isReusedAfter(LocalDateTime now, Duration grace) {
        return rotatedAt != null && now.isAfter(rotatedAt.plus(grace));
    }
}
