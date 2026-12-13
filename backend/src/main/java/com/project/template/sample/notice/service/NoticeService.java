package com.project.template.sample.notice.service;

import java.io.OutputStream;
import java.util.List;
import java.util.Map;

import com.project.template.common.api.PageQuery;
import com.project.template.common.api.PageResponse;
import com.project.template.common.excel.ExcelColumn;
import com.project.template.common.excel.ExcelExporter;
import com.project.template.common.exception.BusinessException;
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
        return PageResponse.of(rows, page, () -> noticeQueryMapper.count(cond));
    }

    public List<NoticeCategoryStat> statsByCategory() {
        return noticeQueryMapper.statsByCategory();
    }

    /** 대용량 엑셀: DB Cursor → SXSSF 스트리밍 (메모리에 전체 목록을 올리지 않음) */
    public void exportExcel(NoticeSearchCondition cond, OutputStream out) {
        ExcelExporter.write(out, "공지사항", EXCEL_COLUMNS, noticeQueryMapper.streamForExcel(cond));
    }

    // ---------------- 단건/CUD: JPA ----------------

    @Transactional
    public NoticeDetail getAndIncreaseView(Long id) {
        // 엔티티를 고치지 않는다 - 수정자·수정 시각 유지, 동시 조회도 모두 센다. 바뀐 행이 없으면 없는 공지
        if (noticeRepository.increaseViewCount(id) == 0) {
            throw new BusinessException(NoticeErrorCode.NOTICE_NOT_FOUND);
        }
        return NoticeDetail.from(findOrThrow(id));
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
        if (!SecurityUtils.isOwnerOrAdmin(notice.getCreatedBy())) {
            throw new BusinessException(NoticeErrorCode.NOTICE_FORBIDDEN);
        }
        if (notice.isArchived()) {
            throw new BusinessException(NoticeErrorCode.NOTICE_ARCHIVED);
        }
        notice.update(req.title(), req.content(), req.category(), req.pinned());
    }

    /** 작성자 본인 또는 ADMIN 만 삭제 (컨트롤러는 ADMIN 만 열어 두었지만 서비스에서도 확인한다) */
    @Transactional
    public void delete(Long id) {
        Notice notice = findOrThrow(id);
        if (!SecurityUtils.isOwnerOrAdmin(notice.getCreatedBy())) {
            throw new BusinessException(NoticeErrorCode.NOTICE_FORBIDDEN);
        }
        noticeRepository.delete(notice);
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
