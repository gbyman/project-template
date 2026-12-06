package com.project.template;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.project.template.security.JwtTokenProvider;
import com.project.template.user.User;
import com.project.template.user.UserRepository;
import com.project.template.user.UserRole;
import jakarta.servlet.http.Cookie;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * API 통합 테스트 베이스 - 실제 Security 필터 체인 + 실제 DB 로 HTTP 요청을 검증한다.
 * <pre>
 * User user = createUser(UserRole.USER);
 * mvc.perform(get("/api/test/items").header(AUTHORIZATION, bearer(user))).andExpect(status().isOk());
 * </pre>
 * 테스트 간 데이터가 공유되므로 사용자는 매번 고유한 loginId 로 만든다.
 *
 * <p>MockMvc 는 실제 서버와 같은 서블릿 필터 체인(TraceIdFilter, Security, 요청 로그)을 적용한다
 * ({@code @AutoConfigureMockMvc}, IntegrationTestBase). MockMvcBuilders 로 직접 만들면 애플리케이션 필터가 빠져
 * traceId 등이 실제와 달라진다.
 */
public abstract class ApiIntegrationTestBase extends IntegrationTestBase {

    protected static final String DEFAULT_PASSWORD = "Test1234!";
    private static final String REFRESH_COOKIE = "refresh_token";

    /** DEFAULT_PASSWORD 의 bcrypt 값 - 사용자마다 다시 계산하지 않는다 (호출마다 수십 ms) */
    private static String defaultPasswordHash;

    @Autowired
    protected UserRepository userRepository;

    @Autowired
    protected PasswordEncoder passwordEncoder;

    @Autowired
    protected JwtTokenProvider jwtTokenProvider;

    @Autowired
    protected MockMvc mvc;

    protected User createUser(UserRole role) {
        return createUser(uniqueId(role.name().toLowerCase() + "-"), role, DEFAULT_PASSWORD);
    }

    protected User createUser(String loginId, UserRole role, String rawPassword) {
        return userRepository.save(new User(loginId, encode(rawPassword), "테스트", null, null, role));
    }

    private String encode(String rawPassword) {
        if (!DEFAULT_PASSWORD.equals(rawPassword)) {
            return passwordEncoder.encode(rawPassword);
        }
        if (defaultPasswordHash == null) {
            defaultPasswordHash = passwordEncoder.encode(DEFAULT_PASSWORD);
        }
        return defaultPasswordHash;
    }

    protected ResultActions login(String loginId, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"%s\",\"password\":\"%s\"}".formatted(loginId, password)));
    }

    protected ResultActions login(User user, String password) throws Exception {
        return login(user.getLoginId(), password);
    }

    /** 로그인·갱신 응답의 refresh token 쿠키 (다음 요청에 그대로 보낸다) */
    protected static Cookie refreshCookie(MvcResult result) {
        return new Cookie(REFRESH_COOKIE, result.getResponse().getCookie(REFRESH_COOKIE).getValue());
    }

    /** 로그인·갱신 응답 본문의 access token */
    protected static String accessToken(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.accessToken");
    }

    /** Authorization 헤더 값 */
    protected String bearer(User user) {
        return "Bearer " + jwtTokenProvider.createAccessToken(user).value();
    }
}
