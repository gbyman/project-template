package com.project.template.common.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;

import com.project.template.ApiIntegrationTestBase;
import com.project.template.user.User;
import com.project.template.user.UserRole;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.util.DateTimeUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** 고아(미확정 TEMP) 첨부파일 정리 통합 테스트: 오래된 TEMP 만 삭제하고 최근 TEMP · CONFIRMED 는 유지한다 */
class AttachmentCleanupServiceIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    AttachmentRepository attachmentRepository;

    @Autowired
    FileStorage fileStorage;

    @Autowired
    AttachmentCleanupService cleanupService;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JwtDecoder jwtDecoder;

    @Autowired
    JwtAuthenticationConverter jwtAuthenticationConverter;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void signInAs(User user) {
        String token = bearer(user).substring("Bearer ".length());
        SecurityContextHolder.getContext().setAuthentication(jwtAuthenticationConverter.convert(jwtDecoder.decode(token)));
    }

    private Attachment upload(String name) {
        String key = fileStorage.store(new ByteArrayInputStream(name.getBytes(StandardCharsets.UTF_8)), name);
        return attachmentRepository.saveAndFlush(new Attachment(name, key, "text/plain", name.length()));
    }

    private AttachmentStatus statusOf(Long id) {
        return attachmentRepository.findById(id).orElseThrow().getStatus();
    }

    @Test
    void ownerConfirmsOwnTemporaryAttachments() {
        signInAs(createUser(UserRole.USER));
        Attachment a = upload("a.txt");
        Attachment b = upload("b.txt");

        cleanupService.confirmAll(List.of(a.getId(), b.getId()));

        assertThat(statusOf(a.getId())).isEqualTo(AttachmentStatus.CONFIRMED);
        assertThat(statusOf(b.getId())).isEqualTo(AttachmentStatus.CONFIRMED);
    }

    /** 다른 사람이 올린 첨부 id 를 자기 글에 붙일 수 없다 - 없는 id 와 같은 404 (존재 여부를 드러내지 않음) */
    @Test
    void cannotConfirmAnotherUsersAttachment() {
        signInAs(createUser(UserRole.USER));
        Attachment others = upload("private.txt");

        signInAs(createUser(UserRole.USER));
        Attachment mine = upload("mine.txt");
        assertThatThrownBy(() -> cleanupService.confirmAll(List.of(mine.getId(), others.getId())))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> cleanupService.confirm(Long.MAX_VALUE))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND));

        assertThat(statusOf(others.getId())).isEqualTo(AttachmentStatus.TEMP);
        assertThat(statusOf(mine.getId())).isEqualTo(AttachmentStatus.TEMP);
    }

    @Test
    void adminMayConfirmAnyAttachment() {
        signInAs(createUser(UserRole.USER));
        Attachment others = upload("user.txt");

        signInAs(createUser(UserRole.ADMIN));
        cleanupService.confirm(others.getId());

        assertThat(statusOf(others.getId())).isEqualTo(AttachmentStatus.CONFIRMED);
    }

    @Test
    void deletesOnlyExpiredTempAttachmentsAndKeepsConfirmedAndRecentOnes() {
        signInAs(createUser(UserRole.ADMIN));
        String oldTempKey = fileStorage.store(new ByteArrayInputStream("old".getBytes(StandardCharsets.UTF_8)), "old.txt");
        String recentTempKey = fileStorage.store(new ByteArrayInputStream("new".getBytes(StandardCharsets.UTF_8)), "new.txt");
        String confirmedKey = fileStorage.store(new ByteArrayInputStream("ok".getBytes(StandardCharsets.UTF_8)), "ok.txt");

        Attachment oldTemp = attachmentRepository.saveAndFlush(new Attachment("old.txt", oldTempKey, "text/plain", 3));
        Attachment recentTemp = attachmentRepository.saveAndFlush(new Attachment("new.txt", recentTempKey, "text/plain", 3));
        Attachment confirmed = attachmentRepository.saveAndFlush(new Attachment("ok.txt", confirmedKey, "text/plain", 2));
        cleanupService.confirm(confirmed.getId());

        LocalDateTime twoDaysAgo = DateTimeUtils.now().minusHours(48);
        jdbc.update("UPDATE attachment SET created_at = ? WHERE id IN (?, ?)", twoDaysAgo, oldTemp.getId(), confirmed.getId());

        int deleted = cleanupService.cleanupOrphans(Duration.ofHours(24));

        assertThat(deleted).isEqualTo(1);
        assertThat(attachmentRepository.findById(oldTemp.getId())).isEmpty();
        assertThat(attachmentRepository.findById(recentTemp.getId())).isPresent();
        assertThat(attachmentRepository.findById(confirmed.getId())).isPresent();
        assertThat(fileStorage.load(recentTempKey).exists()).isTrue();
        assertThat(fileStorage.load(confirmedKey).exists()).isTrue();
        assertThatThrownBy(() -> fileStorage.load(oldTempKey))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND));

        // 정리
        attachmentRepository.deleteById(recentTemp.getId());
        attachmentRepository.deleteById(confirmed.getId());
        fileStorage.delete(recentTempKey);
        fileStorage.delete(confirmedKey);
    }
}
