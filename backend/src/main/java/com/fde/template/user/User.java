package com.fde.template.user;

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

    public void disable() {
        this.enabled = false;
    }
}
