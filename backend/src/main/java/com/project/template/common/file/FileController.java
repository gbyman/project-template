package com.project.template.common.file;

import static com.project.template.common.api.ApiResponse.ok;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import com.project.template.common.api.ApiResponse;
import com.project.template.common.audit.AuditActions;
import com.project.template.common.audit.AuditLog;
import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.util.ControlChars;
import com.project.template.common.util.Texts;
import com.project.template.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 공통 파일 업로드/다운로드. 업무 테이블은 attachment.id 를 FK 로 참조한다.
 * 다운로드는 업로더 본인 · ADMIN 만 기본 허용. 업무별 공개 규칙은 {@link AttachmentAccessPolicy} bean 으로 추가.
 */
@Tag(name = "File", description = "공통 파일 업로드/다운로드")
@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
public class FileController {

    /** attachment.original_name · content_type 컬럼 길이 */
    private static final int MAX_NAME_LENGTH = 255;
    private static final int MAX_CONTENT_TYPE_LENGTH = 100;

    private final FileStorage fileStorage;
    private final AttachmentRepository attachmentRepository;
    private final ObjectProvider<AttachmentAccessPolicy> accessPolicies;

    public record UploadResponse(Long id, String originalName, long sizeBytes) {
    }

    @Operation(summary = "파일 업로드")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<UploadResponse> upload(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            throw new BusinessException(CommonErrorCode.FILE_EMPTY);
        }
        // 제어문자(NUL·개행)는 DB(PostgreSQL 은 NUL 거부)·로그·다운로드 헤더에 들어가지 않게 지운다
        String name = Texts.stripToNull(ControlChars.strip(file.getOriginalFilename()));
        String originalName = name == null ? "unknown" : name;
        if (originalName.length() > MAX_NAME_LENGTH) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT, "file", "파일 이름은 %d자까지입니다.".formatted(MAX_NAME_LENGTH));
        }
        String key;
        try (InputStream in = file.getInputStream()) {
            key = fileStorage.store(in, originalName);
        } catch (IOException e) {
            throw new BusinessException(CommonErrorCode.FILE_IO_ERROR, e);
        }
        try {
            Attachment saved = attachmentRepository.save(
                    new Attachment(originalName, key, normalizeContentType(file.getContentType()), file.getSize()));
            return ok(new UploadResponse(saved.getId(), originalName, saved.getSizeBytes()));
        } catch (RuntimeException e) {
            try {
                fileStorage.delete(key);
            } catch (RuntimeException cleanupFailure) {
                e.addSuppressed(cleanupFailure);
            }
            throw e;
        }
    }

    /** 클라이언트가 보낸 Content-Type 은 검증되지 않은 값 → 해석할 수 없거나 컬럼보다 길면 octet-stream (다운로드·저장 때 500 방지) */
    private static String normalizeContentType(String contentType) {
        if (contentType == null) {
            return null;
        }
        try {
            String normalized = MediaType.parseMediaType(contentType).toString();
            return normalized.length() <= MAX_CONTENT_TYPE_LENGTH ? normalized : MediaType.APPLICATION_OCTET_STREAM_VALUE;
        } catch (InvalidMediaTypeException e) {
            return MediaType.APPLICATION_OCTET_STREAM_VALUE;
        }
    }

    @Operation(summary = "파일 다운로드")
    @AuditLog(action = AuditActions.FILE_DOWNLOAD, targetType = "ATTACHMENT", target = "id")
    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<Resource> download(@PathVariable Long id) {
        Attachment attachment = attachmentRepository.findById(id)
                .filter(a -> a.getStatus() != AttachmentStatus.DELETE_PENDING)
                .filter(this::canRead)
                // 권한이 없으면 403 대신 404 → 다른 사람 파일의 존재 여부도 노출하지 않는다
                .orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
        Resource resource = fileStorage.load(attachment.getStorageKey());
        // 클라이언트가 보낸 Content-Type 은 위조 가능(예: text/html)하므로 다운로드는 항상 octet-stream 으로 고정한다
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(attachment.getOriginalName(), StandardCharsets.UTF_8).build().toString())
                .body(resource);
    }

    /** 업로더 본인 · ADMIN · 업무 규칙({@link AttachmentAccessPolicy}) 중 하나라도 허용하면 다운로드 가능 */
    private boolean canRead(Attachment attachment) {
        return SecurityUtils.isOwnerOrAdmin(attachment.getCreatedBy()) || accessPolicies.orderedStream().anyMatch(policy -> policy.canRead(attachment));
    }
}
