package com.project.template.common.file;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.InputStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockMultipartFile;

/** 업로드: 디스크 저장 뒤 DB 저장이 실패하면 저장한 파일을 지운다 (주인 없는 파일 방지) */
class FileControllerTest {

    @Test
    @SuppressWarnings("unchecked")
    void deletesStoredFile_whenAttachmentSaveFails() {
        FileStorage storage = mock(FileStorage.class);
        AttachmentRepository repository = mock(AttachmentRepository.class);
        when(storage.store(any(InputStream.class), eq("report.txt"))).thenReturn("2026/12/07/key.txt");
        when(repository.save(any(Attachment.class))).thenThrow(new DataAccessResourceFailureException("db down"));
        FileController controller = new FileController(storage, repository, mock(ObjectProvider.class));

        assertThatThrownBy(() -> controller.upload(new MockMultipartFile("file", "report.txt", "text/plain", new byte[] {1})))
                .isInstanceOf(DataAccessResourceFailureException.class);
        verify(storage).delete("2026/12/07/key.txt");
    }
}
