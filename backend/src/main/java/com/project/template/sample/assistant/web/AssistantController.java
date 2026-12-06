package com.project.template.sample.assistant.web;

import static com.project.template.common.api.SseStream.stream;

import com.project.template.sample.assistant.dto.ChatRequest;
import com.project.template.sample.assistant.service.AssistantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * [샘플] 스트림 응답(SSE) 컨트롤러 표준 형태: {@code return stream(out -> ... out.delta(text));}
 */
@Tag(name = "Assistant (sample)", description = "스트림 응답 샘플 - 실제 프로젝트에서 복사 후 삭제")
@RestController
@RequestMapping("/api/assistant")
@RequiredArgsConstructor
public class AssistantController {

    private final AssistantService assistantService;

    @Operation(summary = "AI 답변 스트림 (SSE: delta… → done | error)")
    @PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chat(@Valid @RequestBody ChatRequest request) {
        return stream(out -> assistantService.answer(request.prompt(), out::delta));
    }
}
