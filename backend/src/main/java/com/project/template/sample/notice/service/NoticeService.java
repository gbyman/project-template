package com.project.template.sample.notice.service;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;

import com.project.template.common.api.PageQuery;
import com.project.template.common.api.PageResponse;
import com.project.template.common.excel.ExcelColumn;
import com.project.template.common.excel.ExcelExporter;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.sample.notice.domain.Notice;
import com.project.template.sample.notice.domain.NoticeErrorCode;
import com.project.template.sample.notice.domain.NoticeRepository;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeCategoryStat;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeCreateRequest;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeDetail;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeRow;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeSearchCondition;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeUpdateRequest;
import com.project.template.sample.notice.mapper.NoticeQueryMapper;
import com.project.template.security.SecurityUtils;
import com.project.template.user.UserRole;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.cursor.Cursor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * [샘플] JPA(CUD) + MyBatis(조회) 를 한 서비스에서 함께 쓰는 표준 패턴.
 * 클래스 기본은 readOnly, 쓰기 메서드만 {@code @Transactional} 로 덮어쓴다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NoticeService {

    /** 정렬 허용 목록: API 정렬키 → SQL 컬럼. MyBatis ${} 에는 이 값만 들어간다. */
    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "createdAt", "n.created_at",
            "title", "n.title",
            "viewCount", "n.view_count");

    private static final List<ExcelColumn<NoticeRow>> EXCEL_COLUMNS = List.of(
            ExcelColumn.of("번호", NoticeRow::id, 10),
            ExcelColumn.of("분류", NoticeRow::category, 12),
            ExcelColumn.of("제목", NoticeRow::title, 60),
            ExcelColumn.of("상단고정", NoticeRow::pinned, 10),
            ExcelColumn.of("조회수", NoticeRow::viewCount, 10),
            ExcelColumn.of("작성자", NoticeRow::createdBy, 15),
            ExcelColumn.of("작성일시", NoticeRow::createdAt, 22));

    private final NoticeRepository noticeRepository;
    private final NoticeQueryMapper noticeQueryMapper;

    // ---------------- 조회: MyBatis ----------------

    public PageResponse<NoticeRow> search(NoticeSearchCondition cond, PageQuery page) {
        String sortKey = page.safeSort(SORT_COLUMNS.keySet(), "createdAt");
        List<NoticeRow> rows = noticeQueryMapper.search(cond, SORT_COLUMNS.get(sortKey), page.asc(),
                page.offset(), page.size());
        long total = noticeQueryMapper.count(cond);
        return PageResponse.of(rows, page, total);
    }

    public List<NoticeCategoryStat> statsByCategory() {
        return noticeQueryMapper.statsByCategory();
    }

    /** 대용량 엑셀: DB Cursor → SXSSF 스트리밍 (메모리에 전체 목록을 올리지 않음) */
    public void exportExcel(NoticeSearchCondition cond, OutputStream out) {
        try (Cursor<NoticeRow> cursor = noticeQueryMapper.streamForExcel(cond)) {
            ExcelExporter.write(out, "공지사항", EXCEL_COLUMNS, cursor);
        } catch (IOException e) {
            throw new BusinessException(CommonErrorCode.FILE_IO_ERROR, e);
        }
    }

    // ---------------- 단건/CUD: JPA ----------------

    @Transactional
    public NoticeDetail getAndIncreaseView(Long id) {
        Notice notice = findOrThrow(id);
        notice.increaseViewCount();
        return NoticeDetail.from(notice);
    }

    @Transactional
    public Long create(NoticeCreateRequest req) {
        Notice saved = noticeRepository.save(new Notice(req.title(), req.content(), req.category(), req.pinned()));
        log.info("[Notice] created id={}", saved.getId());
        return saved.getId();
    }

    /** 작성자 본인 또는 ADMIN 만 수정. 공지는 누구나 조회 가능하므로 존재를 숨기지 않고 403 */
    @Transactional
    public void update(Long id, NoticeUpdateRequest req) {
        Notice notice = findOrThrow(id);
        boolean isAuthor = SecurityUtils.currentLoginId().map(notice::isWrittenBy).orElse(false);
        if (!isAuthor && !SecurityUtils.hasRole(UserRole.ADMIN.name())) {
            throw new BusinessException(NoticeErrorCode.NOTICE_FORBIDDEN);
        }
        if (notice.isArchived()) {
            throw new BusinessException(NoticeErrorCode.NOTICE_ARCHIVED);
        }
        notice.update(req.title(), req.content(), req.category(), req.pinned());
    }

    @Transactional
    public void delete(Long id) {
        noticeRepository.delete(findOrThrow(id));
        log.info("[Notice] deleted id={}", id);
    }

    /**
     * JPA 저장 직후 같은 트랜잭션에서 MyBatis 로 조회하는 예시.
     * saveAndFlush 로 INSERT 를 DB 에 먼저 반영해야 MyBatis count 에 포함된다.
     */
    @Transactional
    public long createAndCount(NoticeCreateRequest req) {
        noticeRepository.saveAndFlush(new Notice(req.title(), req.content(), req.category(), req.pinned()));
        return noticeQueryMapper.count(new NoticeSearchCondition(null, null, null, null));
    }

    private Notice findOrThrow(Long id) {
        return noticeRepository.findById(id)
                .orElseThrow(() -> new BusinessException(NoticeErrorCode.NOTICE_NOT_FOUND));
    }
}
