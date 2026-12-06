package com.project.template.sample.notice.web;

import static com.project.template.common.api.ApiResponse.ok;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.project.template.common.api.ApiResponse;
import com.project.template.common.api.PageQuery;
import com.project.template.common.api.PageResponse;
import com.project.template.common.util.DateTimeUtils;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeCategoryStat;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeCreateRequest;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeDetail;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeRow;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeSearchCondition;
import com.project.template.sample.notice.dto.NoticeDtos.NoticeUpdateRequest;
import com.project.template.sample.notice.service.NoticeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * [샘플] REST 컨트롤러 표준 형태.
 * - 반환은 항상 ApiResponse
 * - 검색조건/페이지는 query string → record 바인딩 (@ModelAttribute)
 * - 권한은 URL(SecurityConfig) 또는 메서드(@PreAuthorize) 로
 */
@Tag(name = "Notice (sample)", description = "샘플 도메인 - 실제 프로젝트에서 복사 후 삭제")
@RestController
@RequestMapping("/api/notices")
@RequiredArgsConstructor
public class NoticeController {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final NoticeService noticeService;

    @Operation(summary = "목록 검색 (MyBatis 동적 SQL + 서버 페이징)")
    @GetMapping
    public ApiResponse<PageResponse<NoticeRow>> search(@Valid @ModelAttribute NoticeSearchCondition cond,
                                                        @ModelAttribute PageQuery page) {
        return ok(noticeService.search(cond, page));
    }

    @Operation(summary = "분류별 통계 (MyBatis)")
    @GetMapping("/stats")
    public ApiResponse<List<NoticeCategoryStat>> stats() {
        return ok(noticeService.statsByCategory());
    }

    @Operation(summary = "엑셀 다운로드 (검색조건 기준 전체, 스트리밍)")
    @GetMapping("/excel")
    public void excel(@Valid @ModelAttribute NoticeSearchCondition cond, HttpServletResponse response)
            throws IOException {
        String filename = "공지사항_" + DateTimeUtils.now().format(DateTimeUtils.DATE_TIME_COMPACT) + ".xlsx";
        response.setContentType(XLSX);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString());
        noticeService.exportExcel(cond, response.getOutputStream());
    }

    @Operation(summary = "상세 (JPA, 조회수 증가)")
    @GetMapping("/{id}")
    public ApiResponse<NoticeDetail> get(@PathVariable Long id) {
        return ok(noticeService.getAndIncreaseView(id));
    }

    @Operation(summary = "등록 (JPA)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Long> create(@Valid @RequestBody NoticeCreateRequest request) {
        return ok(noticeService.create(request));
    }

    @Operation(summary = "수정 (JPA dirty checking)")
    @PutMapping("/{id}")
    public ApiResponse<Void> update(@PathVariable Long id, @Valid @RequestBody NoticeUpdateRequest request) {
        noticeService.update(id, request);
        return ok();
    }

    @Operation(summary = "삭제 (ADMIN 전용 - @PreAuthorize 예시)")
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        noticeService.delete(id);
        return ok();
    }
}
