package com.project.template.sample.notice;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.sample.notice.domain.NoticeRepository;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;

/** 공지 수정 권한: 작성자 본인 또는 ADMIN. 공지는 누구나 읽을 수 있으므로 404 가 아닌 403. */
class NoticeAccessIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    NoticeRepository noticeRepository;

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
}
