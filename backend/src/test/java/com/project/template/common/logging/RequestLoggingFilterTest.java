package com.project.template.common.logging;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.project.template.config.properties.AppProperties;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.util.ContentCachingResponseWrapper;

class RequestLoggingFilterTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(RequestLoggingFilter.class);
    private Level previousLevel;

    @BeforeEach
    void enableBodyLogging() {
        previousLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);   // body 캡처는 DEBUG 일 때만 동작
    }

    @AfterEach
    void restore() {
        logger.setLevel(previousLevel);
    }

    /** include-body=true 필터를 통과시켜 다음 체인이 받은 response 를 돌려준다 */
    private ServletResponse responseSeenByChain(MockHttpServletRequest request) throws Exception {
        RequestLoggingFilter filter = new RequestLoggingFilter(new AppProperties(null, null, null, null,
                new AppProperties.RequestLog(true, true, 2048), null, null, null, null, null));
        AtomicReference<ServletResponse> seen = new AtomicReference<>();
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> seen.set(res));
        return seen.get();
    }

    @Test
    void jsonRequest_responseBodyIsCaptured() throws Exception {
        // 기준선: 이 설정에서 일반 JSON 요청은 캡처된다 (아래 테스트가 의미 있음을 보장)
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/items");
        request.setContentType("application/json");

        assertThat(responseSeenByChain(request)).isInstanceOf(ContentCachingResponseWrapper.class);
    }

    @Test
    void eventStreamRequest_isNotBuffered() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/stream");
        request.setContentType("application/json");
        request.addHeader("Accept", "text/event-stream, application/json");

        assertThat(responseSeenByChain(request)).isNotInstanceOf(ContentCachingResponseWrapper.class);
    }
}
