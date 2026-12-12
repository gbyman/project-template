package com.project.template.support;

import static com.project.template.common.api.ApiResponse.ok;
import static com.project.template.common.api.SseStream.stream;
import static org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.project.template.common.api.ApiResponse;
import com.project.template.common.audit.AuditContext;
import com.project.template.common.audit.AuditLog;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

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

    /** 비동기 응답 - 대상은 비동기로 넘어가기 전에 넣는다 */
    @AuditLog(action = "TEST_ASYNC", targetType = "USER")
    @GetMapping(value = "/async", produces = TEXT_EVENT_STREAM_VALUE)
    public SseEmitter async() {
        AuditContext.targets("USER", List.of("x", "y"));
        return stream(out -> out.delta("done"));
    }

    /** 응답을 이미 보낸 뒤 실패 (엑셀을 쓰다 연결이 끊긴 경우 등) - 상태 코드는 200 으로 남는다 */
    @AuditLog(action = "TEST_COMMITTED_FAIL")
    @GetMapping("/committed-then-fail")
    public void committedThenFail(HttpServletResponse response) throws IOException {
        response.getOutputStream().write("partial".getBytes(StandardCharsets.UTF_8));
        response.flushBuffer();
        throw new BusinessException(CommonErrorCode.FILE_IO_ERROR);
    }

    @GetMapping("/plain")
    public ApiResponse<Void> plain() {
        return ok();
    }
}
