package com.project.template.common.file;

import static com.project.template.common.file.AttachmentStatus.DELETE_PENDING;
import static com.project.template.common.file.AttachmentStatus.TEMP;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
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

    /** 없거나 정리 중이거나 다른 사람이 올린 첨부가 하나라도 있으면 404 (아무것도 확정하지 않음). */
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
                || !attachments.stream().allMatch(a -> a.getStatus() != DELETE_PENDING
                        && SecurityUtils.isOwnerOrAdmin(a.getCreatedBy()))) {
            throw new BusinessException(CommonErrorCode.NOT_FOUND);
        }
        attachments.forEach(Attachment::confirm);
    }

    /**
     * 오래된 임시 첨부와 이전 정리에서 남은 첨부를 삭제한다.
     * <p>삭제 대기 상태를 커밋한 후 파일을 지우고, 성공한 항목만 DB에서 제거한다.
     * @return 이번 실행에서 파일 삭제를 확인하고 DB 행까지 제거한 건수
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public int cleanupOrphans(Duration retention) {
        LocalDateTime cutoff = DateTimeUtils.now().minus(retention);
        int totalDeleted = 0;
        long afterId = 0;
        while (true) {
            List<Attachment> candidates = attachmentRepository.findCleanupCandidates(
                    afterId, cutoff, TEMP, DELETE_PENDING, PageRequest.of(0, BATCH_SIZE));
            List<Attachment> pending = batchTransaction.execute(tx -> candidates.stream()
                    .filter(a -> a.getStatus() == DELETE_PENDING
                            || attachmentRepository.markForDeletionIfExpired(a.getId(), cutoff, TEMP, DELETE_PENDING) == 1)
                    .toList());

            List<Long> deletedIds = new ArrayList<>();
            for (Attachment attachment : pending) {
                try {
                    fileStorage.delete(attachment.getStorageKey());
                    deletedIds.add(attachment.getId());
                } catch (RuntimeException e) {
                    log.warn("첨부파일 삭제 실패. 다음 정리에서 재시도합니다. id={}", attachment.getId(), e);
                }
            }
            if (!deletedIds.isEmpty()) {
                totalDeleted += batchTransaction.execute(tx -> attachmentRepository.deletePending(deletedIds, DELETE_PENDING));
            }
            if (candidates.size() < BATCH_SIZE) {
                return totalDeleted;
            }
            // 삭제에 실패한 행도 건너뛰어 이번 실행의 뒤쪽 첨부는 계속 처리한다.
            afterId = candidates.getLast().getId();
        }
    }
}
