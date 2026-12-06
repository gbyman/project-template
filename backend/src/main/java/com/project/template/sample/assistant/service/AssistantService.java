package com.project.template.sample.assistant.service;

import java.util.function.Consumer;

import com.project.template.sample.assistant.generator.AssistantTextGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * [샘플] AI 답변.
 * DB 트랜잭션을 걸지 않는다: 스트림이 수 분 이어질 수 있어 커넥션을 잡고 있으면 풀이 고갈된다.
 * (이력 저장 등은 생성 전/후에 짧은 트랜잭션으로 따로 처리)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AssistantService {

    private final AssistantTextGenerator generator;

    public void answer(String prompt, Consumer<String> onToken) {
        log.info("[Assistant] answer promptLength={}", prompt.length());   // 질문 내용은 개인정보가 섞일 수 있어 남기지 않는다
        generator.generate(prompt, onToken);
    }
}
