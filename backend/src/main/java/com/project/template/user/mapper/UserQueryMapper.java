package com.project.template.user.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.project.template.user.dto.UserAdminDtos.UserRow;
import com.project.template.user.dto.UserAdminDtos.UserSearchCondition;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.annotations.Param;

/** 관리자 사용자 목록 검색. SQL: resources/mapper/user/UserQueryMapper.xml */
@Mapper
public interface UserQueryMapper {

    /** now: 잠금 판정 기준 시각 (로그인 판정 User#isLocked 와 같은 JVM 시각) */
    List<UserRow> search(@Param("cond") UserSearchCondition cond,
                         @Param("sortColumn") String sortColumn,
                         @Param("asc") boolean asc,
                         @Param("now") LocalDateTime now,
                         @Param("offset") long offset,
                         @Param("limit") int limit);

    long count(@Param("cond") UserSearchCondition cond);

    /** 엑셀 다운로드 - 검색 조건 기준 전체 (최신 등록순, 스트리밍) */
    Cursor<UserRow> streamForExcel(@Param("cond") UserSearchCondition cond, @Param("now") LocalDateTime now);
}
