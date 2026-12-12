package com.project.template.common.file;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AttachmentRepository extends JpaRepository<Attachment, Long> {

    List<Attachment> findByStatusAndCreatedAtBeforeOrderByIdAsc(
            AttachmentStatus status, LocalDateTime cutoff, Pageable pageable);
}
