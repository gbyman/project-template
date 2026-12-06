package com.project.template.support;

import static com.project.template.common.api.ApiResponse.ok;
import static com.project.template.common.api.SseStream.stream;

import java.util.List;

import com.project.template.common.api.ApiResponse;
import com.project.template.common.api.PageQuery;
import com.project.template.common.api.PageResponse;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 테스트 전용 API (/api/test/**) - test 소스에만 있어 운영 빌드에 포함되지 않는다.
 * 보안 · 응답 형식 같은 공통 기능을 샘플 도메인 없이 검증하기 위해 쓴다 (샘플을 지워도 테스트가 남는다).
 */
@RestController
@RequestMapping("/api/test")
public class TestApiController {

    /** 이 id 로 조회하면 BusinessException(NOT_FOUND) */
    public static final long MISSING_ID = 404;

    private final TestStreamScript script;

    public TestApiController(TestStreamScript script) {
        this.script = script;
    }

    public record TestItem(long id, String name) {
    }

    public record TestItemRequest(@NotBlank @Size(max = 50) String name) {
    }

    public record TestStreamRequest(@NotBlank String prompt) {
    }

    @GetMapping("/items")
    public ApiResponse<PageResponse<TestItem>> list(@ModelAttribute PageQuery page) {
        return ok(PageResponse.of(List.of(new TestItem(1, "item-1"), new TestItem(2, "item-2")), page, 2));
    }

    @GetMapping("/items/{id}")
    public ApiResponse<TestItem> get(@PathVariable long id) {
        if (id == MISSING_ID) {
            throw new BusinessException(CommonErrorCode.NOT_FOUND);
        }
        return ok(new TestItem(id, "item-" + id));
    }

    @PostMapping("/items")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Long> create(@Valid @RequestBody TestItemRequest request) {
        return ok(1L);
    }

    @PutMapping("/items/{id}")
    public ApiResponse<Void> update(@PathVariable long id) {
        return ok();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/items/{id}")
    public ApiResponse<Void> delete(@PathVariable long id) {
        return ok();
    }

    /** 스트림 응답: 동작은 테스트가 TestStreamScript 로 정한다 */
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamScript(@Valid @RequestBody TestStreamRequest request) {
        return stream(out -> script.run(request.prompt(), out::delta));
    }
}
