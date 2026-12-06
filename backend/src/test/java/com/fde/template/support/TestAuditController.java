package com.fde.template.support;

import static com.fde.template.common.api.ApiResponse.ok;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.fde.template.common.api.ApiResponse;
import com.fde.template.common.audit.AuditContext;
import com.fde.template.common.audit.AuditLog;
import com.fde.template.common.exception.BusinessException;
import com.fde.template.common.exception.CommonErrorCode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 감사 기록 인터셉터 검증용 API (test 소스 전용) */
@RestController
@RequestMapping("/api/test/audit")
public class TestAuditController {

    /** 사유 필수 다운로드 핸들러가 실행된 횟수 - 사유 없는 요청이 핸들러 전에 거부되는지 확인 */
    public static final AtomicInteger DOWNLOAD_HANDLED = new AtomicInteger();

    @AuditLog(action = "TEST_ACTION", targetType = "ITEM", target = "itemId")
    @PostMapping("/items/{itemId}")
    public ApiResponse<Void> item(@PathVariable String itemId) {
        return ok();
    }

    @AuditLog(action = "TEST_CONFLICT")
    @PostMapping("/conflict")
    public ApiResponse<Void> conflict() {
        throw new BusinessException(CommonErrorCode.CONFLICT);
    }

    @AuditLog(action = "TEST_DOWNLOAD", targetType = "USER", requireReason = true)
    @GetMapping("/download")
    public ApiResponse<Void> download() {
        DOWNLOAD_HANDLED.incrementAndGet();
        AuditContext.count(3);
        return ok();
    }

    @AuditLog(action = "TEST_LIST", targetType = "USER")
    @GetMapping("/list")
    public ApiResponse<Void> list() {
        AuditContext.targets("USER", List.of("a", "b"));
        return ok();
    }

    @GetMapping("/plain")
    public ApiResponse<Void> plain() {
        return ok();
    }
}
