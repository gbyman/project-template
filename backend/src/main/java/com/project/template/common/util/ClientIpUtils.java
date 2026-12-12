package com.project.template.common.util;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 클라이언트 IP 주소 추출 · 정규화 유틸.
 *
 * <h3>보안 원칙</h3>
 * <ul>
 *   <li>기본 {@link #resolve(HttpServletRequest)} 는 {@code request.getRemoteAddr()} 만 사용한다.
 *       이 템플릿은 {@code server.forward-headers-strategy=framework} 와 앞단 nginx 의 {@code X-Forwarded-For} 덮어쓰기로
 *       실제 접속 IP 가 이미 {@code getRemoteAddr()} 에 반영되므로, 클라이언트가 위조한 헤더를 직접 읽지 않아야 안전하다.</li>
 *   <li>{@code ForwardedHeaderFilter} 를 쓰지 않는 별도 환경에서 신뢰 프록시 헤더를 직접 읽어야 할 때만
 *       {@link #resolveFromProxyHeaders(HttpServletRequest)} 를 사용한다 (신뢰 프록시 뒤에서만 호출).</li>
 * </ul>
 */
public final class ClientIpUtils {

    private static final int MAX_IP_LENGTH = 45;   // IPv6 최대 길이(IPv4-mapped 포함)
    private static final List<String> PROXY_HEADERS = List.of(
            "X-Forwarded-For", "X-Real-IP", "Proxy-Client-IP", "WL-Proxy-Client-IP");
    /** IPv4·IPv6 리터럴 문자만 허용 (DNS lookup 방지) */
    private static final Pattern IP_LITERAL = Pattern.compile("^[0-9a-fA-F:.]+$");
    private static final String IPV4_MAPPED_PREFIX = "::ffff:";

    private ClientIpUtils() {
    }

    /**
     * 현재 HTTP 요청의 클라이언트 IP (기본 안전 경로).
     * IPv4-mapped IPv6({@code ::ffff:10.0.0.1})는 IPv4({@code 10.0.0.1})로 정규화한다.
     */
    public static String resolve(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String normalized = normalize(request.getRemoteAddr());
        if (normalized != null) {
            return normalized;
        }
        String fallback = Texts.stripToNull(ControlChars.strip(request.getRemoteAddr()));
        return fallback == null ? null : fallback.substring(0, Math.min(fallback.length(), MAX_IP_LENGTH));
    }

    /**
     * 신뢰할 수 있는 리버스 프록시 뒤에서 {@code ForwardedHeaderFilter} 없이 프록시 헤더를 직접 읽어야 할 때 사용한다.
     * {@code X-Forwarded-For}(첫 번째 유효 IP) → {@code X-Real-IP} → {@code Proxy-Client-IP} →
     * {@code WL-Proxy-Client-IP} → {@code getRemoteAddr()} 순으로 찾는다.
     */
    public static String resolveFromProxyHeaders(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        for (String header : PROXY_HEADERS) {
            String raw = request.getHeader(header);
            if (raw == null || raw.isBlank()) {
                continue;
            }
            for (String candidate : raw.split(",")) {
                String normalized = normalize(candidate);
                if (normalized != null) {
                    return normalized;
                }
            }
        }
        return resolve(request);
    }

    /** 현재 스레드에 바인딩된 HTTP 요청의 클라이언트 IP (웹 요청 밖이면 empty) */
    public static Optional<String> currentClientIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return Optional.ofNullable(resolve(attrs.getRequest()));
        }
        return Optional.empty();
    }

    /**
     * IP 문자열을 검증·정규화한다. 유효한 IP 리터럴이 아니거나 {@code unknown} 이면 {@code null}.
     * DNS 조회를 절대 일으키지 않도록 문자 집합을 먼저 검증한다.
     */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String s = ControlChars.strip(raw).trim();
        if (s.isEmpty() || "unknown".equalsIgnoreCase(s)) {
            return null;
        }
        // RFC 7239 / 프록시 포맷 "[2001:db8::1]:443" 또는 "1.2.3.4:12345" 에서 포트·대괄호 제거
        if (s.startsWith("[")) {
            int close = s.indexOf(']');
            if (close < 0) {
                return null;
            }
            s = s.substring(1, close);
        } else if (s.indexOf(':') != -1 && s.indexOf(':') == s.lastIndexOf(':')) {
            // 콜론이 1개면 IPv4:port
            s = s.substring(0, s.indexOf(':'));
        }
        // IPv6 zone index (%eth0) 제거
        int zone = s.indexOf('%');
        if (zone >= 0) {
            s = s.substring(0, zone);
        }
        if (s.length() > MAX_IP_LENGTH || !IP_LITERAL.matcher(s).matches()) {
            return null;
        }
        // IPv4-mapped IPv6 (::ffff:1.2.3.4) → IPv4 로 정리
        if (s.toLowerCase(Locale.ROOT).startsWith(IPV4_MAPPED_PREFIX)) {
            String v4 = s.substring(IPV4_MAPPED_PREFIX.length());
            if (isValidLiteral(v4, Inet4Address.class)) {
                return v4;
            }
        }
        try {
            // IP_LITERAL 통과 후에는 호스트명이 아니므로 InetAddress.getByName 이 DNS 조회 없이 파싱만 수행
            InetAddress addr = InetAddress.getByName(s);
            if (addr instanceof Inet4Address) {
                return addr.getHostAddress();
            }
            if (addr instanceof Inet6Address) {
                return addr.getHostAddress();
            }
            return null;
        } catch (UnknownHostException e) {
            return null;
        }
    }

    private static boolean isValidLiteral(String candidate, Class<? extends InetAddress> expectedType) {
        if (!IP_LITERAL.matcher(candidate).matches()) {
            return false;
        }
        try {
            return expectedType.isInstance(InetAddress.getByName(candidate));
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
