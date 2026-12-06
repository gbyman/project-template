package com.project.template.sample.notice.mapper;

import java.util.List;

import com.project.template.sample.notice.dto.NoticeDtos.NoticeCategoryStat;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeRow;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeSearchCondition;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.cursor.Cursor;

/**
 * MyBatis: 동적 검색 / 통계 / 대용량 스트리밍 조회.
 * SQL: resources/mapper/notice/NoticeQueryMapper.xml
 */
@Mapper
public interface NoticeQueryMapper {

    List<NoticeRow> search(@Param("cond") NoticeSearchCondition cond,
                           @Param("sortColumn") String sortColumn,
                           @Param("asc") boolean asc,
                           @Param("offset") long offset,
                           @Param("limit") int limit);

    long count(@Param("cond") NoticeSearchCondition cond);

    List<NoticeCategoryStat> statsByCategory();

    /** 엑셀 다운로드용 스트리밍 조회. 반드시 @Transactional 안에서 사용하고 close 해야 한다. */
    Cursor<NoticeRow> streamForExcel(@Param("cond") NoticeSearchCondition cond);
}
