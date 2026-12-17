package com.project.template.common.file;

import java.io.InputStream;

import org.springframework.core.io.Resource;

/**
 * 파일 저장소 추상화. 기본 구현은 로컬 디스크({@link LocalFileStorage}).
 * 고객 환경에 따라 Azure Blob / S3 / NAS / 사내 문서보안(DRM) 연동 구현체로 교체한다.
 */
public interface FileStorage {

    /** @return 저장소 내부 key (예: 2026/12/01/uuid.pdf). DB 에는 이 key 를 저장한다. */
    String store(InputStream content, String originalFilename);

    Resource load(String storageKey);

    /** 이미 없는 파일은 성공으로 처리하고, 삭제할 수 없으면 예외를 던진다. */
    void delete(String storageKey);
}
