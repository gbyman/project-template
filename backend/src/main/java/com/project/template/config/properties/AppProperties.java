package com.project.template.config.properties;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 애플리케이션 공통 설정 ({@code app.*}).
 * 고객사마다 달라지는 값은 모두 여기로 모으고, 운영에서는 환경변수로 주입한다.
 */
@ConfigurationProperties("app")
public record AppProperties(
        Jwt jwt,
        Cors cors,
        Crypto crypto,
        Async async,
        RequestLog requestLog,
        File file,
        @DefaultValue Login login,
        @DefaultValue Stream stream) {

    public record Jwt(
            /* Base64 인코딩된 256bit 이상 HMAC 키 */
            String secret,
            @DefaultValue("project-template") String issuer,
            @DefaultValue("30m") Duration accessTokenTtl,
            @DefaultValue("14d") Duration refreshTokenTtl,
            /* 회전된 refresh token 을 다시 쓸 수 있는 시간 - 여러 탭이 동시에 refresh 해도 로그아웃되지 않게 */
            @DefaultValue("10s") Duration refreshReuseGrace,
            /* refresh token cookie 의 Secure 속성 (운영: true) */
            @DefaultValue("true") boolean cookieSecure) {
    }

    public record Cors(@DefaultValue List<String> allowedOrigins) {
    }

    public record Crypto(
            /* Base64 인코딩된 256bit AES 키 (개인정보 컬럼 암호화) */
            String aesKey) {
    }

    public record Async(
            /* virtual thread executor 동시 실행 제한. -1 = 무제한 (DB pool 크기 고려) */
            @DefaultValue("-1") int concurrencyLimit) {
    }

    public record RequestLog(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("false") boolean includeBody,
            @DefaultValue("2048") int maxBodyLength) {
    }

    /** 로그인 무차별 대입 방지: maxFailures 회 연속 실패 시 lockDuration 동안 잠금 */
    public record Login(
            @DefaultValue("5") int maxFailures,
            @DefaultValue("15m") Duration lockDuration) {
    }

    /** 스트림 응답(SSE): timeout 초과 시 C408 에러 이벤트 후 종료, heartbeat 주기로 ": ping" 전송 */
    public record Stream(
            @DefaultValue("5m") Duration timeout,
            @DefaultValue("15s") Duration heartbeat) {
    }

    public record File(
            @DefaultValue("./data/files") String basePath,
            @DefaultValue({"pdf", "png", "jpg", "jpeg", "gif", "xlsx", "xls", "docx", "pptx", "txt", "csv", "zip"})
            List<String> allowedExtensions) {
    }
}
