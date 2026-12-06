package com.project.template.sample.assistant.generator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.project.template.common.api.StreamCancelledException;
import org.junit.jupiter.api.Test;

class FakeAssistantTextGeneratorTest {

    private final FakeAssistantTextGenerator generator = new FakeAssistantTextGenerator(Duration.ZERO);

    @Test
    void streamsAnswerWordByWord_joiningBackToTheFullAnswer() {
        List<String> tokens = new ArrayList<>();

        generator.generate("휴가 신청 방법", tokens::add);

        assertThat(tokens).hasSizeGreaterThan(5);
        assertThat(String.join("", tokens))
                .isEqualTo(FakeAssistantTextGenerator.answerFor("휴가 신청 방법"))
                .contains("\"휴가 신청 방법\"");
    }

    @Test
    void quotesAtMost30CharactersOfThePrompt() {
        String answer = FakeAssistantTextGenerator.answerFor("가".repeat(100));

        assertThat(answer).contains("가".repeat(30) + "…").doesNotContain("가".repeat(31));
    }

    /** 30 '글자' 기준 (UTF-16 단위로 자르면 이모지 같은 서로게이트 쌍이 반으로 잘려 깨진다) */
    @Test
    void quoteCutsAtCharacterBoundary_neverSplittingAnEmoji() {
        String answer = FakeAssistantTextGenerator.answerFor("가".repeat(29) + "😀😀");

        assertThat(answer).contains("가".repeat(29) + "😀…");
        assertThat(answer.codePoints()).as("짝 없는 서로게이트(깨진 문자)")
                .noneMatch(cp -> cp >= Character.MIN_SURROGATE && cp <= Character.MAX_SURROGATE);
    }

    @Test
    void stopsAsSoonAsTheStreamIsCancelled() {
        AtomicInteger received = new AtomicInteger();

        assertThatThrownBy(() -> generator.generate("질문", token -> {
            if (received.incrementAndGet() == 3) {
                throw new StreamCancelledException("client disconnected");
            }
        })).isInstanceOf(StreamCancelledException.class);
        assertThat(received).hasValue(3);
    }
}
