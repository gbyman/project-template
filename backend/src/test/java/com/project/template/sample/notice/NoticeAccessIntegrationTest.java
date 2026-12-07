package com.project.template.sample.notice;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.common.exception.BusinessException;
import com.project.template.sample.notice.domain.NoticeErrorCode;
import com.project.template.sample.notice.service.NoticeService;
import com.project.template.sample.notice.domain.NoticeRepository;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;

/** 공지 수정 권한: 작성자 본인 또는 ADMIN. 공지는 누구나 읽을 수 있으므로 404 가 아닌 403. */
class NoticeAccessIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    NoticeRepository noticeRepository;

    @Autowired
    NoticeService noticeService;

    @Autowired
    JwtDecoder jwtDecoder;

    @Autowired
    JwtAuthenticationConverter jwtAuthenticationConverter;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    /** 서비스를 HTTP 없이 부를 때 - 그 사용자의 실제 토큰으로 SecurityContext 를 채운다 */
    private void signInAs(User user) {
        String token = bearer(user).substring("Bearer ".length());
        SecurityContextHolder.getContext().setAuthentication(jwtAuthenticationConverter.convert(jwtDecoder.decode(token)));
    }

    private static String body(String title) {
        return "{\"title\":\"%s\",\"content\":\"내용\",\"category\":\"GENERAL\",\"pinned\":false}".formatted(title);
    }

    private Long create(User author) throws Exception {
        String res = mvc.perform(post("/api/notices").header(AUTHORIZATION, bearer(author))
                        .contentType(MediaType.APPLICATION_JSON).content(body("원래 제목")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(res, "$.data")).longValue();
    }

    private ResultActions update(User user, Long id, String title) throws Exception {
        return mvc.perform(put("/api/notices/{id}", id).header(AUTHORIZATION, bearer(user))
                .contentType(MediaType.APPLICATION_JSON).content(body(title)));
    }

    private String titleOf(Long id) {
        return noticeRepository.findById(id).orElseThrow().getTitle();
    }

    @Test
    void authorCanUpdateOwnNotice() throws Exception {
        User author = createUser(UserRole.USER);
        Long id = create(author);

        update(author, id, "작성자가 수정").andExpect(status().isOk());
        assertThat(titleOf(id)).isEqualTo("작성자가 수정");
    }

    @Test
    void otherUserCannotUpdate() throws Exception {
        User author = createUser(UserRole.USER);
        User other = createUser(UserRole.USER);
        Long id = create(author);

        update(other, id, "남이 수정")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("N003"));
        assertThat(titleOf(id)).isEqualTo("원래 제목");
    }

    @Test
    void adminCanUpdateAnyNotice() throws Exception {
        User author = createUser(UserRole.USER);
        User admin = createUser(UserRole.ADMIN);
        Long id = create(author);

        update(admin, id, "관리자가 수정").andExpect(status().isOk());
        assertThat(titleOf(id)).isEqualTo("관리자가 수정");
    }

    /** 컨트롤러는 ADMIN 만 열어 두었지만, 다른 경로(배치·다른 서비스)로 불려도 서비스가 막는다 */
    @Test
    void deleteIsCheckedInService_notOnlyByController() throws Exception {
        User author = createUser(UserRole.USER);
        User other = createUser(UserRole.USER);
        Long id = create(author);

        signInAs(other);
        assertThatThrownBy(() -> noticeService.delete(id))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(NoticeErrorCode.NOTICE_FORBIDDEN));
        assertThat(noticeRepository.existsById(id)).isTrue();

        signInAs(author);
        noticeService.delete(id);
        assertThat(noticeRepository.existsById(id)).isFalse();
    }
}
