package com.project.template.common.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;

import com.project.template.IntegrationTestBase;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.util.DateTimeUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** 고아(미확정 TEMP) 첨부파일 정리 통합 테스트: 오래된 TEMP 만 삭제하고 최근 TEMP · CONFIRMED 는 유지한다 */
class AttachmentCleanupServiceIntegrationTest extends IntegrationTestBase {

    @Autowired
    AttachmentRepository attachmentRepository;

    @Autowired
    FileStorage fileStorage;

    @Autowired
    AttachmentCleanupService cleanupService;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void deletesOnlyExpiredTempAttachmentsAndKeepsConfirmedAndRecentOnes() {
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
