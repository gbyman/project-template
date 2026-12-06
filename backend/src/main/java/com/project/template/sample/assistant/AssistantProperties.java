package com.project.template.sample.assistant;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** [샘플] {@code app.assistant.*} - 가짜 생성기가 단어 사이에 쉬는 시간 */
@ConfigurationProperties("app.assistant")
public record AssistantProperties(@DefaultValue("50ms") Duration fakeDelay) {
}
