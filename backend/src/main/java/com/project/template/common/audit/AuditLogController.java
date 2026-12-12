package com.project.template.common.audit;

import static com.project.template.common.api.ApiResponse.ok;

import java.time.LocalDate;

import com.project.template.common.api.ApiResponse;
import com.project.template.common.api.PageQuery;
import com.project.template.common.api.PageResponse;
import com.project.template.common.audit.dto.AuditLogDtos.AuditLogRow;
import com.project.template.common.audit.dto.AuditLogDtos.AuditLogSearch;
import com.project.template.common.audit.dto.AuditLogDtos.AuditVerifyResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 감사 로그 조회 · 무결성 확인 (/api/admin/** = ADMIN). 조회 자체도 감사 로그에 남는다 */
@Tag(name = "Admin - Audit Log", description = "감사 로그 · 개인정보 접속기록 (ADMIN)")
@RestController
@RequestMapping("/api/admin/audit-logs")
@RequiredArgsConstructor
public class AuditLogController {

    private final AuditLogQueryService auditLogQueryService;

    @Operation(summary = "감사 로그 검색 (최신순). 기간은 [from, toExclusive), from 없으면 최근 7일")
    @AuditLog(action = AuditActions.AUDIT_LOG_VIEW)
    @GetMapping
    public ApiResponse<PageResponse<AuditLogRow>> search(@Valid @ModelAttribute AuditLogSearch cond,
                                                         @ModelAttribute PageQuery page) {
        return ok(auditLogQueryService.search(cond, page));
    }

    @Operation(summary = "무결성 확인", description = "기간(최대 31일) 안 기록의 HMAC 체인을 다시 계산해 변조·삭제를 찾는다")
    @AuditLog(action = AuditActions.AUDIT_LOG_VERIFY)
    @GetMapping("/verify")
    public ApiResponse<AuditVerifyResult> verify(
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate toExclusive) {
        return ok(auditLogQueryService.verify(from, toExclusive));
    }
}
