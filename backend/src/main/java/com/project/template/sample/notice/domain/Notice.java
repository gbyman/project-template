package com.project.template.sample.notice.domain;

import java.time.LocalDateTime;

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
import org.hibernate.annotations.DynamicUpdate;

/**
 * [샘플 도메인] 공지사항.
 * 새 도메인을 만들 때 이 패키지(sample/notice) 구조를 복사해서 시작한다. 실제 프로젝트에서는 삭제.
 */
@Getter
@Entity
@DynamicUpdate   // 조회수 증가가 content(최대 2만 자)까지 다시 쓰지 않도록 바뀐 컬럼만 UPDATE
@Table(name = "notice")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notice extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private NoticeCategory category;

    @Column(nullable = false)
    private boolean pinned;

    @Column(name = "view_count", nullable = false)
    private long viewCount;

    @Column(nullable = false)
    private boolean archived;

    @Column(name = "archived_at")
    private LocalDateTime archivedAt;

    public Notice(String title, String content, NoticeCategory category, boolean pinned) {
        this.title = title;
        this.content = content;
        this.category = category;
        this.pinned = pinned;
    }

    /** 변경 메서드는 setter 대신 의미 있는 이름으로 (dirty checking 으로 UPDATE) */
    public void update(String title, String content, NoticeCategory category, boolean pinned) {
        this.title = title;
        this.content = content;
        this.category = category;
        this.pinned = pinned;
    }

    public void increaseViewCount() {
        this.viewCount++;
    }
}
