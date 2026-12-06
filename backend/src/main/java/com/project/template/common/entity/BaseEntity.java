package com.project.template.common.entity;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.LastModifiedBy;

/**
 * 생성/수정 시각 + 생성/수정자(loginId). 업무 테이블은 기본적으로 이 클래스를 상속한다.
 * 작성자는 {@code JpaConfig#auditorAware} 가 SecurityContext 에서 꺼낸다 (배치/비로그인 = "system").
 */
@Getter
@MappedSuperclass
public abstract class BaseEntity extends BaseTimeEntity {

    @CreatedBy
    @Column(name = "created_by", nullable = false, updatable = false, length = 50)
    private String createdBy;

    @LastModifiedBy
    @Column(name = "updated_by", nullable = false, length = 50)
    private String updatedBy;
}
