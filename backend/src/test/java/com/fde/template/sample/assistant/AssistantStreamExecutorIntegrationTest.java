package com.fde.template.sample.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.fde.template.ApiIntegrationTestBase;
import com.fde.template.sample.assistant.AssistantStreamIntegrationTest.ScriptedGenerator;
import com.fde.template.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 스트림은 공용 executor 의 동시 실행 제한(app.async.concurrency-limit, DB 풀 크기 이하 권장)을 쓰지 않는다.
 * 스트림이 그 permit 을 몇 분씩 잡으면 @Async 작업과 다음 요청이 막힌다.
 */
@Import(AssistantStreamIntegrationTest.Config.class)
@TestPropertySource(properties = "app.async.concurrency-limit=1")
class AssistantStreamExecutorIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    ScriptedGenerator generator;

    @Test
    void streamDoesNotBlockTheRequestThreadWhenAsyncConcurrencyIsLimited() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean finished = new AtomicBoolean();
        generator.behavior = (prompt, out) -> {
            try {
                release.await(3, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            out.accept("끝");
            finished.set(true);
        };

        MvcResult started = mvc.perform(post("/api/assistant/chat")
                        .header(AUTHORIZATION, bearer(createUser(UserRole.USER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
                        .content("{\"prompt\":\"q\"}"))
                .andExpect(request().asyncStarted())
                .andReturn();

        assertThat(finished).as("요청 스레드는 생성이 끝나기를 기다리지 않고 바로 스트림을 시작해야 한다").isFalse();
        release.countDown();
        MvcResult done = mvc.perform(asyncDispatch(started)).andExpect(status().isOk()).andReturn();
        assertThat(done.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("event:delta").contains("event:done");
    }
}
