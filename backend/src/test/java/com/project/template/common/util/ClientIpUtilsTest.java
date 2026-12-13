package com.project.template.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class ClientIpUtilsTest {

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void resolveUsesRemoteAddrAndIgnoresSpoofedProxyHeaders() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.5");
        request.addHeader("X-Forwarded-For", "198.51.100.99");
        request.addHeader("X-Real-IP", "203.0.113.88");

        assertThat(ClientIpUtils.resolve(request)).isEqualTo("10.0.0.5");
    }

    @Test
    void normalizesIpv4MappedIpv6BracketsPortAndZoneId() {
        assertThat(ClientIpUtils.normalize("::ffff:192.0.2.10")).isEqualTo("192.0.2.10");
        assertThat(ClientIpUtils.normalize("192.0.2.10:54321")).isEqualTo("192.0.2.10");
        assertThat(ClientIpUtils.normalize("[2001:db8::1]:443")).isEqualTo("2001:db8:0:0:0:0:0:1");
        assertThat(ClientIpUtils.normalize("fe80::1%eth0")).isEqualTo("fe80:0:0:0:0:0:0:1");
        assertThat(ClientIpUtils.normalize("unknown")).isNull();
        assertThat(ClientIpUtils.normalize("evil.example.com")).isNull();
    }

    @Test
    void resolveFromProxyHeadersPicksFirstValidClientIp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", "unknown, 203.0.113.5, 10.0.0.1");

        assertThat(ClientIpUtils.resolveFromProxyHeaders(request)).isEqualTo("203.0.113.5");
    }

    @Test
    void currentClientIpReadsFromRequestContextHolder() {
        assertThat(ClientIpUtils.currentClientIp()).isEmpty();

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("::ffff:198.51.100.7");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThat(ClientIpUtils.currentClientIp()).contains("198.51.100.7");
    }

    /** IP 모양 검사만 통과한 이름('cafe', '1.2.3.4.5')으로 DNS 조회를 하지 않는다 (요청 스레드가 외부 이름 조회에 묶임) */
    @Test
    void normalizeNeverResolvesNames() {
        RecordingInetAddressResolverProvider.LOOKUPS.clear();

        assertThat(ClientIpUtils.normalize("cafe")).isNull();
        assertThat(ClientIpUtils.normalize("dead.beef")).isNull();
        assertThat(ClientIpUtils.normalize("1.2.3.4.5")).isNull();
        assertThat(ClientIpUtils.normalize("198.51.100.7")).isEqualTo("198.51.100.7");
        assertThat(ClientIpUtils.normalize("2001:db8::1")).isEqualTo("2001:db8:0:0:0:0:0:1");

        assertThat(RecordingInetAddressResolverProvider.LOOKUPS).isEmpty();
    }
}
