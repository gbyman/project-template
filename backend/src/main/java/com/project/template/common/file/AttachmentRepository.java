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

    @Query("""
            select a from Attachment a
            where a.id > :afterId and (
                a.status = :pending or (a.status = :temp and a.createdAt < :cutoff)
            )
            order by a.id
            """)
    List<Attachment> findCleanupCandidates(@Param("afterId") long afterId, @Param("cutoff") LocalDateTime cutoff,
                                           @Param("temp") AttachmentStatus temp, @Param("pending") AttachmentStatus pending,
                                           Pageable pageable);

    @Modifying
    @Query("""
            update Attachment a set a.status = :pending
            where a.id = :id and a.status = :temp and a.createdAt < :cutoff
            """)
    int markForDeletionIfExpired(@Param("id") Long id, @Param("cutoff") LocalDateTime cutoff,
                                 @Param("temp") AttachmentStatus temp, @Param("pending") AttachmentStatus pending);

    @Modifying
    @Query("delete from Attachment a where a.id in :ids and a.status = :pending")
    int deletePending(@Param("ids") Collection<Long> ids, @Param("pending") AttachmentStatus pending);
}
