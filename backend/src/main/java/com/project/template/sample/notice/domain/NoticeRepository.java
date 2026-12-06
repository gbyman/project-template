package com.project.template.sample.notice.domain;

import org.springframework.data.jpa.repository.JpaRepository;

/** JPA: 단건 CRUD 담당. 목록 검색/통계/엑셀은 NoticeQueryMapper(MyBatis). */
public interface NoticeRepository extends JpaRepository<Notice, Long> {
}
