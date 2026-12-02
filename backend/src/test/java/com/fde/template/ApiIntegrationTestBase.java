package com.fde.template;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

import java.util.UUID;

import com.fde.template.security.JwtTokenProvider;
import com.fde.template.user.User;
import com.fde.template.user.UserRepository;
import com.fde.template.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * API 통합 테스트 베이스 - 실제 Security 필터 체인 + 실제 DB 로 HTTP 요청을 검증한다.
 * <pre>
 * User user = createUser(UserRole.USER);
 * mvc.perform(get("/api/notices").header(AUTHORIZATION, bearer(user))).andExpect(status().isOk());
 * </pre>
 * 테스트 간 데이터가 공유되므로 사용자는 매번 고유한 loginId 로 만든다.
 */
public abstract class ApiIntegrationTestBase extends IntegrationTestBase {

    protected static final String DEFAULT_PASSWORD = "Test1234!";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    protected UserRepository userRepository;

    @Autowired
    protected PasswordEncoder passwordEncoder;

    @Autowired
    protected JwtTokenProvider jwtTokenProvider;

    protected MockMvc mvc;

    @BeforeEach
    void setUpMockMvc() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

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
