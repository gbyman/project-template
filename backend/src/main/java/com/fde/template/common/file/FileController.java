package com.fde.template.common.file;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import com.fde.template.common.api.ApiResponse;
import com.fde.template.common.exception.BusinessException;
import com.fde.template.common.exception.CommonErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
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

/** 공통 파일 업로드/다운로드. 업무 테이블은 attachment.id 를 FK 로 참조한다. */
@Tag(name = "File", description = "공통 파일 업로드/다운로드")
@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
public class FileController {

    private final FileStorage fileStorage;
    private final AttachmentRepository attachmentRepository;

    public record UploadResponse(Long id, String originalName, long sizeBytes) {
    }

    @Operation(summary = "파일 업로드")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    public ApiResponse<UploadResponse> upload(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            throw new BusinessException(CommonErrorCode.FILE_EMPTY);
        }
        String originalName = file.getOriginalFilename() == null ? "unknown" : file.getOriginalFilename();
        try (InputStream in = file.getInputStream()) {
            String key = fileStorage.store(in, originalName);
            Attachment saved = attachmentRepository.save(
                    new Attachment(originalName, key, file.getContentType(), file.getSize()));
            return ApiResponse.ok(new UploadResponse(saved.getId(), originalName, saved.getSizeBytes()));
        } catch (IOException e) {
            throw new BusinessException(CommonErrorCode.FILE_IO_ERROR, e);
        }
    }

    @Operation(summary = "파일 다운로드")
    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<Resource> download(@PathVariable Long id) {
        Attachment attachment = attachmentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
        Resource resource = fileStorage.load(attachment.getStorageKey());
        return ResponseEntity.ok()
                .contentType(attachment.getContentType() != null
                        ? MediaType.parseMediaType(attachment.getContentType())
                        : MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(attachment.getOriginalName(), StandardCharsets.UTF_8).build().toString())
                .body(resource);
    }
}
