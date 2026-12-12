package com.project.template.common.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.InputStream;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

    @Test
    @SuppressWarnings("unchecked")
    void rejectsATooLongFileNameBeforeStoring() {
        FileStorage storage = mock(FileStorage.class);
        FileController controller = new FileController(storage, mock(AttachmentRepository.class), mock(ObjectProvider.class));
        String name = "a".repeat(252) + ".txt";   // 256자 - original_name 컬럼은 255

        assertThatThrownBy(() -> controller.upload(new MockMultipartFile("file", name, "text/plain", new byte[] {1})))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_INPUT));
        verifyNoInteractions(storage);
    }

    @Test
    @SuppressWarnings("unchecked")
    void storesATooLongContentTypeAsOctetStream() {
        FileStorage storage = mock(FileStorage.class);
        AttachmentRepository repository = mock(AttachmentRepository.class);
        when(storage.store(any(InputStream.class), eq("a.txt"))).thenReturn("2026/12/07/key.txt");
        when(repository.save(any(Attachment.class))).thenAnswer(inv -> inv.getArgument(0));
        FileController controller = new FileController(storage, repository, mock(ObjectProvider.class));
        String type = "text/plain;charset=utf-8;x=" + "y".repeat(100);   // content_type 컬럼은 100

        controller.upload(new MockMultipartFile("file", "a.txt", type, new byte[] {1}));

        ArgumentCaptor<Attachment> saved = ArgumentCaptor.forClass(Attachment.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getContentType()).isEqualTo("application/octet-stream");
    }
}
