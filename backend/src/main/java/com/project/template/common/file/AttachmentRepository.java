package com.project.template.common.file;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AttachmentRepository extends JpaRepository<Attachment, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Attachment> findByIdInOrderByIdAsc(Collection<Long> ids);

    List<Attachment> findByStatusAndCreatedAtBeforeOrderByIdAsc(
            AttachmentStatus status, LocalDateTime cutoff, Pageable pageable);

    @Modifying
    @Query("""
            delete from Attachment a
            where a.id = :id and a.status = :status and a.createdAt < :cutoff
            """)
    int deleteIfExpired(@Param("id") Long id, @Param("status") AttachmentStatus status,
                        @Param("cutoff") LocalDateTime cutoff);
}
