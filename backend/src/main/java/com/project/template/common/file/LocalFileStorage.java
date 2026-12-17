package com.project.template.common.file;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.common.util.DateTimeUtils;
import com.project.template.config.properties.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 로컬 디스크 저장소. 컨테이너 환경에서는 base-path 를 PV(PersistentVolume)/NAS 마운트 경로로 지정한다.
 * <ul>
 *   <li>저장 파일명은 UUID (원본 파일명은 DB 에만 저장) → 경로 조작/덮어쓰기 방지</li>
 *   <li>확장자 whitelist 검증 (app.file.allowed-extensions)</li>
 *   <li>load/delete 시 base-path 밖 접근(path traversal) 차단</li>
 * </ul>
 */
@Slf4j
@Component
public class LocalFileStorage implements FileStorage {

    private final Path basePath;
    private final AppProperties.File props;

    public LocalFileStorage(AppProperties appProperties) {
        this.props = appProperties.file();
        this.basePath = Path.of(props.basePath()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(basePath);
        } catch (IOException e) {
            throw new IllegalStateException("파일 저장 경로를 만들 수 없습니다: " + basePath, e);
        }
    }

    @Override
    public String store(InputStream content, String originalFilename) {
        String ext = extractExtension(originalFilename);
        if (!props.allowedExtensions().contains(ext)) {
            throw new BusinessException(CommonErrorCode.FILE_EXTENSION_NOT_ALLOWED);
        }
        InputStream validated;
        try {
            validated = FileSignatureValidator.validateAndRewind(content, ext);
        } catch (IOException e) {
            throw new BusinessException(CommonErrorCode.FILE_IO_ERROR, e);
        }
        LocalDate today = DateTimeUtils.today();
        String key = "%d/%02d/%02d/%s.%s".formatted(
                today.getYear(), today.getMonthValue(), today.getDayOfMonth(), UUID.randomUUID(), ext);
        Path target = resolveSafely(key);
        try {
            Files.createDirectories(target.getParent());
            Files.copy(validated, target, StandardCopyOption.REPLACE_EXISTING);
            return key;
        } catch (IOException e) {
            deleteQuietly(target);   // 업로드가 중간에 끊기면 쓰다 만 파일을 남기지 않는다
            throw new BusinessException(CommonErrorCode.FILE_IO_ERROR, e);
        }
    }

    @Override
    public Resource load(String storageKey) {
        try {
            Path path = resolveSafely(storageKey);
            Resource resource = new UrlResource(path.toUri());
            if (!resource.exists()) {
                throw new BusinessException(CommonErrorCode.NOT_FOUND);
            }
            return resource;
        } catch (IOException e) {
            throw new BusinessException(CommonErrorCode.FILE_IO_ERROR, e);
        }
    }

    @Override
    public void delete(String storageKey) {
        try {
            Files.deleteIfExists(resolveSafely(storageKey));
        } catch (IOException e) {
            throw new BusinessException(CommonErrorCode.FILE_IO_ERROR, e);
        }
    }

    private Path resolveSafely(String key) {
        Path resolved = basePath.resolve(key).normalize();
        if (!resolved.startsWith(basePath)) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT, "잘못된 파일 경로입니다.");
        }
        return resolved;
    }

    private static String extractExtension(String filename) {
        String ext = StringUtils.getFilenameExtension(filename);
        if (!StringUtils.hasText(ext)) {
            throw new BusinessException(CommonErrorCode.FILE_EXTENSION_NOT_ALLOWED);
        }
        return ext.toLowerCase(Locale.ROOT);
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("[File] partial file cleanup failed path={}", path, e);
        }
    }
}
