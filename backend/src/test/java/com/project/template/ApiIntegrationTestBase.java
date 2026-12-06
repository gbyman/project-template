package com.project.template;

import java.util.UUID;

import com.project.template.security.JwtTokenProvider;
import com.project.template.user.User;
import com.project.template.user.UserRepository;
import com.project.template.user.UserRole;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

/**
 * API 통합 테스트 베이스 - 실제 Security 필터 체인 + 실제 DB 로 HTTP 요청을 검증한다.
 * <pre>
 * User user = createUser(UserRole.USER);
 * mvc.perform(get("/api/test/items").header(AUTHORIZATION, bearer(user))).andExpect(status().isOk());
 * </pre>
 * 테스트 간 데이터가 공유되므로 사용자는 매번 고유한 loginId 로 만든다.
 *
 * <p>{@code @AutoConfigureMockMvc}: 실제 서버와 같은 서블릿 필터 체인(TraceIdFilter, Security, 요청 로그)을 적용한다.
 * MockMvcBuilders 로 직접 만들면 애플리케이션 필터가 빠져 traceId 등이 실제와 달라진다.
 */
@AutoConfigureMockMvc
public abstract class ApiIntegrationTestBase extends IntegrationTestBase {

    protected static final String DEFAULT_PASSWORD = "Test1234!";

    @Autowired
    protected UserRepository userRepository;

    @Autowired
    protected PasswordEncoder passwordEncoder;

    @Autowired
    protected JwtTokenProvider jwtTokenProvider;

    @Autowired
    protected MockMvc mvc;

    protected User createUser(UserRole role) {
        String loginId = role.name().toLowerCase() + "-" + UUID.randomUUID().toString().substring(0, 8);
        return userRepository.save(new User(loginId, passwordEncoder.encode(DEFAULT_PASSWORD),
                "테스트", null, null, role));
    }

    /** Authorization 헤더 값 */
    protected String bearer(User user) {
        return "Bearer " + jwtTokenProvider.createAccessToken(user).value();
    }
}
