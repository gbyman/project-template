package com.project.template.sample.assistant.generator;

import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

import com.project.template.common.api.StreamCancelledException;
import com.project.template.sample.assistant.AssistantProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * [샘플] 가짜 AI. 질문을 인용한 정해진 답변을 단어 단위로 천천히 보낸다 (app.assistant.fake-delay).
 */
@Component
public class FakeAssistantTextGenerator implements AssistantTextGenerator {

    private static final int QUOTE_MAX = 30;

    private final Duration delay;

    @Autowired
    public FakeAssistantTextGenerator(AssistantProperties properties) {
        this(properties.fakeDelay());
    }

    FakeAssistantTextGenerator(Duration delay) {
        this.delay = delay;
    }

    @Override
    public void generate(String prompt, Consumer<String> onToken) {
        for (String token : tokens(answerFor(prompt))) {
            pause();
            onToken.accept(token);
        }
    }

    static String answerFor(String prompt) {
        String quote = prompt.strip();
        // 글자(code point) 기준으로 자른다: UTF-16 단위로 자르면 이모지가 반으로 잘려 깨진다
        if (quote.codePointCount(0, quote.length()) > QUOTE_MAX) {
            quote = quote.substring(0, quote.offsetByCodePoints(0, QUOTE_MAX)) + "…";
        }
        return "\"" + quote + "\" 에 대한 샘플 답변입니다.\n"
                + "이 문장은 가짜 생성기(FakeAssistantTextGenerator)가 단어 단위로 보내고 있습니다. "
                + "실제 AI 를 연결하려면 AssistantTextGenerator 구현체를 추가하세요.";
    }

    /** 공백을 앞 단어에 붙여 자른다 → 다시 이어 붙이면 원문과 같다 */
    private static List<String> tokens(String text) {
        return List.of(text.split("(?<=\\s)"));
    }

    private void pause() {
        if (delay.isZero()) {
            return;
        }
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StreamCancelledException("interrupted", e);
        }
    }
}
