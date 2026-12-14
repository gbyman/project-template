package com.project.template.common.file;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.util.DateTimeUtils;
import com.project.template.security.SecurityUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 첨부파일 확정 및 고아(미연결 TEMP) 파일 정리 서비스.
 * <p>
 * 업무 엔티티 저장 시 {@link #confirm(Long)} 또는 {@link #confirmAll(Collection)} 을 호출해 첨부를 확정한다.
 * 확정은 올린 사람 본인 또는 ADMIN 만 할 수 있다 (다른 사람의 첨부 id 를 자기 글에 붙이지 못하게).
 * 확정되지 않은 채 보관 기간({@code app.file.orphan-retention})이 지난 임시 파일은 스케줄러가 DB 와 저장소에서 함께 지운다.
 */
@Slf4j
@Service
@Transactional(readOnly = true)
public class AttachmentCleanupService {

    private static final int BATCH_SIZE = 100;

    private final AttachmentRepository attachmentRepository;
    private final FileStorage fileStorage;
    private final TransactionTemplate batchTransaction;

    public AttachmentCleanupService(AttachmentRepository attachmentRepository, FileStorage fileStorage,
                                    PlatformTransactionManager transactionManager) {
        this.attachmentRepository = attachmentRepository;
        this.fileStorage = fileStorage;
        this.batchTransaction = new TransactionTemplate(transactionManager);
    }

    @Transactional
    public void confirm(Long id) {
        if (id != null) {
            confirmAll(List.of(id));
        }
    }

    /** 없거나 다른 사람이 올린 첨부가 하나라도 있으면 404 (아무것도 확정하지 않음). 이미 확정된 본인 첨부는 그대로 둔다 */
    @Transactional
    public void confirmAll(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        Set<Long> unique = new HashSet<>(ids);
        unique.remove(null);
        if (unique.isEmpty()) {
            return;
        }
        List<Attachment> attachments = attachmentRepository.findByIdInOrderByIdAsc(unique);
        if (attachments.size() != unique.size()
                || !attachments.stream().allMatch(a -> SecurityUtils.isOwnerOrAdmin(a.getCreatedBy()))) {
            throw new BusinessException(CommonErrorCode.NOT_FOUND);
        }
        attachments.forEach(Attachment::confirm);
    }

    /**
     * {@code retention} 이전에 업로드됐지만 확정되지 않은 TEMP 첨부를 DB 와 저장소에서 삭제한다. @return 삭제 건수
     * <p>묶음마다 짧은 트랜잭션으로 행을 지우고, 커밋된 뒤에 파일을 지운다 (커밋이 실패하면 행과 파일이 함께 남는다).
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public int cleanupOrphans(Duration retention) {
        LocalDateTime cutoff = DateTimeUtils.now().minus(retention);
        int totalDeleted = 0;
        while (true) {
            CleanupBatch batch = batchTransaction.execute(status -> {
                List<Attachment> orphans = attachmentRepository.findByStatusAndCreatedAtBeforeOrderByIdAsc(
                        AttachmentStatus.TEMP, cutoff, PageRequest.of(0, BATCH_SIZE));
                List<String> deletedKeys = orphans.stream()
                        .filter(attachment -> attachmentRepository.deleteIfExpired(
                                attachment.getId(), AttachmentStatus.TEMP, cutoff) == 1)
                        .map(Attachment::getStorageKey)
                        .toList();
                return new CleanupBatch(orphans.size(), deletedKeys);
            });
            batch.deletedKeys().forEach(fileStorage::delete);
            totalDeleted += batch.deletedKeys().size();
            if (batch.candidateCount() < BATCH_SIZE) {
                return totalDeleted;
            }
        }
    }

    private record CleanupBatch(int candidateCount, List<String> deletedKeys) {
    }
}
