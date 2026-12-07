package com.project.template.security;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.project.template.config.properties.AppProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * 인증/인가 설정 - Stateless JWT.
 *
 * <h3>구조</h3>
 * <ul>
 *   <li>Access Token: HS256 JWT (기본 30분). Authorization: Bearer 헤더로 전달. 프론트는 메모리에만 보관.</li>
 *   <li>Refresh Token: 랜덤 문자열, HttpOnly + SameSite=Strict cookie (path=/api/auth). DB 에는 해시만 저장, 사용 시 회전(rotation).</li>
 *   <li>JWT 검증은 Spring Security 표준 OAuth2 Resource Server(Nimbus) 사용 → 별도 JWT 라이브러리 불필요.</li>
 * </ul>
 *
 * <h3>고객사 SSO 로 바꿀 때</h3>
 * OIDC(Keycloak, Azure AD/Entra ID 등)면 {@link #jwtDecoder} 를 {@code NimbusJwtDecoder.withIssuerLocation(...)} 로 바꾸고
 * 로그인 API 를 제거하면 된다. SAML 은 spring-boot-starter-security-saml2 로 별도 구성.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private static final String[] PUBLIC_ENDPOINTS = {
            "/api/auth/login", "/api/auth/refresh", "/api/auth/logout",
            "/actuator/health/**", "/actuator/info",
            "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**",
            "/error"
    };

    @Bean
    @ConditionalOnWebApplication   // 명령 모드(create-admin 등)는 웹 서버 없이 뜬다
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   RestAuthenticationEntryPoint authenticationEntryPoint,
                                                   RestAccessDeniedHandler accessDeniedHandler,
                                                   @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver)
            throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)          // stateless API + SameSite=Strict cookie
                .cors(Customizer.withDefaults())
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(h -> h.frameOptions(f -> f.deny()))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(PUBLIC_ENDPOINTS).permitAll()
                        .requestMatchers("/actuator/**").hasRole("ADMIN")
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .bearerTokenResolver(cookieAuthAwareBearerTokenResolver())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .addFilterAfter(new UserMdcFilter(), BearerTokenAuthenticationFilter.class)
                .addFilterAfter(new PasswordChangeRequiredFilter(resolver, passwordChangeAllowed()),
                        BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    /**
     * 로그인·refresh·로그아웃은 access token 을 쓰지 않는다 (아이디/비밀번호 또는 refresh cookie).
     * 여기서 Bearer 헤더를 읽으면 만료된 토큰 때문에 401 이 나서 로그아웃이 refresh token 을 지우지 못한다.
     */
    static BearerTokenResolver cookieAuthAwareBearerTokenResolver() {
        PathPatternRequestMatcher.Builder path = PathPatternRequestMatcher.withDefaults();
        RequestMatcher tokenless = new OrRequestMatcher(
                path.matcher("/api/auth/login"), path.matcher("/api/auth/refresh"), path.matcher("/api/auth/logout"));
        DefaultBearerTokenResolver delegate = new DefaultBearerTokenResolver();
        return request -> tokenless.matches(request) ? null : delegate.resolve(request);
    }

    /** 비밀번호 변경이 필요한 토큰(pwc)으로도 호출할 수 있는 요청 - 공개 API + 내 정보 + 비밀번호 변경 */
    static RequestMatcher passwordChangeAllowed() {
        PathPatternRequestMatcher.Builder path = PathPatternRequestMatcher.withDefaults();
        List<RequestMatcher> matchers = new ArrayList<>();
        for (String pattern : PUBLIC_ENDPOINTS) {
            matchers.add(path.matcher(pattern));
        }
        matchers.add(path.matcher(HttpMethod.GET, "/api/auth/me"));
        matchers.add(path.matcher(HttpMethod.POST, "/api/auth/password"));
        return new OrRequestMatcher(matchers);
    }

    // ------------------------------------------------------------------
    // JWT
    // ------------------------------------------------------------------

    @Bean
    public SecretKey jwtSecretKey(AppProperties properties) {
        String secret = properties.jwt().secret();
        if (!StringUtils.hasText(secret)) {
            throw new IllegalStateException("app.jwt.secret (JWT_SECRET) 가 설정되지 않았습니다. "
                    + "생성: openssl rand -base64 32");
        }
        byte[] keyBytes = Base64.getDecoder().decode(secret);
        if (keyBytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET 은 Base64 인코딩된 256bit(32byte) 이상이어야 합니다.");
        }
        return new SecretKeySpec(keyBytes, "HmacSHA256");
    }

    @Bean
    public JwtEncoder jwtEncoder(SecretKey jwtSecretKey) {
        return NimbusJwtEncoder.withSecretKey(jwtSecretKey).algorithm(MacAlgorithm.HS256).build();
    }

    @Bean
    public JwtDecoder jwtDecoder(SecretKey jwtSecretKey, AppProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtSecretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        // 기본 검증(exp/nbf, clock skew 60s) + issuer 검증
        OAuth2TokenValidator<Jwt> validator = new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(properties.jwt().issuer()));
        decoder.setJwtValidator(validator);
        return decoder;
    }

    /** JWT "roles" claim → ROLE_xxx 권한, principal name = sub(loginId) */
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(JwtTokenProvider.CLAIM_ROLES);
        authorities.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        // {bcrypt}... 형태. 고객사 레거시 해시(sha256 등) 마이그레이션 시 DelegatingPasswordEncoder 로 병행 가능
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    // ------------------------------------------------------------------
    // CORS - nginx 가 같은 origin 으로 프록시하면 필요 없음. 프론트/백 도메인이 다를 때만 설정.
    // ------------------------------------------------------------------

    @Bean
    public CorsConfigurationSource corsConfigurationSource(AppProperties properties) {
        List<String> origins = properties.cors() == null ? List.of() : properties.cors().allowedOrigins();
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("X-Trace-Id", "Content-Disposition"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
