package com.project.template.sample.notice.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** JPA: 단건 CRUD 담당. 목록 검색/통계/엑셀은 NoticeQueryMapper(MyBatis). */
public interface NoticeRepository extends JpaRepository<Notice, Long> {

    /**
     * 조회수 +1 (원자적 UPDATE). 엔티티를 고쳐 저장하면 감사 컬럼(수정자·수정 시각)이 조회한 사람으로 바뀌고,
     * 동시에 조회한 요청끼리 같은 값을 덮어써 조회수가 빠진다.
     */
    @Modifying(clearAutomatically = true)
    @Query("update Notice n set n.viewCount = n.viewCount + 1 where n.id = :id")
    int increaseViewCount(@Param("id") Long id);
}
