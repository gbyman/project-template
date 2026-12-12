package com.project.template.common.file;

import com.project.template.common.entity.BaseEntity;
import jakarta.persistence.Column;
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

/** 첨부파일 메타데이터. 실제 파일은 FileStorage 에, DB 에는 storageKey 만 저장. */
@Getter
@Entity
@Table(name = "attachment")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Attachment extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "original_name", nullable = false, length = 255)
    private String originalName;

    @Column(name = "storage_key", nullable = false, unique = true, length = 255)
    private String storageKey;

    @Column(name = "content_type", length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AttachmentStatus status = AttachmentStatus.TEMP;

    public Attachment(String originalName, String storageKey, String contentType, long sizeBytes) {
        this.originalName = originalName;
        this.storageKey = storageKey;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.status = AttachmentStatus.TEMP;
    }

    /** 업무 엔티티 저장 시 첨부를 확정해 고아 파일 정리 대상에서 제외한다 */
    public void confirm() {
        this.status = AttachmentStatus.CONFIRMED;
    }

    public boolean isTemporary() {
        return this.status == AttachmentStatus.TEMP;
    }
}
