package com.project.template.sample.assistant.generator;

import java.util.function.Consumer;

/**
 * AI 답변 생성기 - 실제 AI 연동 시 교체 지점.
 * <p>
 * 고객사 AI(Azure OpenAI, 사내 LLM 등)를 붙일 때 이 인터페이스 구현체를 {@code @Primary} bean 으로 등록하거나
 * {@link FakeAssistantTextGenerator} 를 삭제한다. 제공사의 스트리밍 응답에서 텍스트 조각이 올 때마다 onToken 을 호출한다.
 * <p>
 * onToken 이 {@code StreamCancelledException} 을 던지면(사용자 중지/연결 끊김) 잡지 말고 그대로 던져
 * AI 호출을 즉시 끝낸다 (비용 절감).
 */
public interface AssistantTextGenerator {

    void generate(String prompt, Consumer<String> onToken);
}
