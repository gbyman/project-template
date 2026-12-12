package com.project.template.common.file;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import com.project.template.common.util.DateTimeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 첨부파일 확정 및 고아(미연결 TEMP) 파일 정리 서비스.
 * <p>
 * 업무 엔티티 저장 시 {@link #confirm(Long)} 또는 {@link #confirmAll(Collection)} 을 호출해 첨부를 확정한다.
 * 확정되지 않은 채 보관 기간({@code app.file.orphan-retention})이 지난 임시 파일은 스케줄러가 DB 와 저장소에서 함께 지운다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AttachmentCleanupService {

    private static final int BATCH_SIZE = 100;

    private final AttachmentRepository attachmentRepository;
    private final FileStorage fileStorage;

    @Transactional
    public void confirm(Long id) {
        if (id == null) {
            return;
        }
        attachmentRepository.findById(id).ifPresent(Attachment::confirm);
    }

    @Transactional
    public void confirmAll(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        attachmentRepository.findAllById(ids).forEach(Attachment::confirm);
    }

    /** {@code retention} 이전에 업로드됐지만 확정되지 않은 TEMP 첨부를 DB 와 저장소에서 삭제한다. @return 삭제 건수 */
    @Transactional
    public int cleanupOrphans(Duration retention) {
        LocalDateTime cutoff = DateTimeUtils.now().minus(retention);
        int totalDeleted = 0;
        while (true) {
            List<Attachment> orphans = attachmentRepository.findByStatusAndCreatedAtBeforeOrderByIdAsc(
                    AttachmentStatus.TEMP, cutoff, PageRequest.of(0, BATCH_SIZE));
            if (orphans.isEmpty()) {
                break;
            }
            List<String> keys = orphans.stream().map(Attachment::getStorageKey).toList();
            attachmentRepository.deleteAllInBatch(orphans);
            keys.forEach(fileStorage::delete);
            totalDeleted += orphans.size();
            if (orphans.size() < BATCH_SIZE) {
                break;
            }
        }
        return totalDeleted;
    }
}
