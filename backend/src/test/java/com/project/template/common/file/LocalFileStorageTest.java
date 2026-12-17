package com.project.template.common.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;
import com.project.template.config.properties.AppProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalFileStorageTest {

    private static LocalFileStorage storage(Path dir, List<String> extensions) {
        AppProperties app = mock(AppProperties.class);
        when(app.file()).thenReturn(new AppProperties.File(dir.toString(), extensions, Duration.ofHours(24)));
        return new LocalFileStorage(app);
    }

    @Test
    void reportsDeleteFailureAndAcceptsAnAlreadyMissingFile(@TempDir Path dir) throws IOException {
        LocalFileStorage storage = storage(dir, List.of("txt"));
        Path nonEmptyDirectory = Files.createDirectory(dir.resolve("occupied"));
        Files.createFile(nonEmptyDirectory.resolve("child.txt"));

        assertThatThrownBy(() -> storage.delete("occupied"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.FILE_IO_ERROR));
        assertThatCode(() -> storage.delete("already-missing.txt")).doesNotThrowAnyException();
    }

    @Test
    void removesThePartialFileWhenTheUploadBreaksMidway(@TempDir Path dir) throws IOException {
        LocalFileStorage storage = storage(dir, List.of("txt"));
        InputStream breaksMidway = new InputStream() {
            private int sent;

            @Override
            public int read() throws IOException {
                if (sent++ < 10_000) {
                    return 'a';
                }
                throw new IOException("client disconnected");
            }
        };

        assertThatThrownBy(() -> storage.store(breaksMidway, "a.txt")).isInstanceOf(BusinessException.class);
        try (Stream<Path> files = Files.walk(dir)) {
            assertThat(files.filter(Files::isRegularFile).toList()).isEmpty();
        }
    }

    @Test
    void storesValidMagicByteFilesIntact(@TempDir Path dir) throws IOException {
        LocalFileStorage storage = storage(dir, List.of("png", "pdf", "xlsx", "txt"));
        byte[] png = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01, 0x02};
        byte[] pdf = "%PDF-1.7\nbody".getBytes(StandardCharsets.US_ASCII);
        byte[] xlsx = {0x50, 0x4B, 0x03, 0x04, 0x14, 0x00};

        String pngKey = storage.store(new ByteArrayInputStream(png), "logo.png");
        String pdfKey = storage.store(new ByteArrayInputStream(pdf), "guide.pdf");
        String xlsxKey = storage.store(new ByteArrayInputStream(xlsx), "report.xlsx");

        assertThat(storage.load(pngKey).getContentAsByteArray()).containsExactly(png);
        assertThat(storage.load(pdfKey).getContentAsByteArray()).containsExactly(pdf);
        assertThat(storage.load(xlsxKey).getContentAsByteArray()).containsExactly(xlsx);
    }

    @Test
    void rejectsSpoofedExtensionBeforeWritingToDisk(@TempDir Path dir) throws IOException {
        LocalFileStorage storage = storage(dir, List.of("png", "pdf", "txt"));
        byte[] html = "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8);
        byte[] binary = {0x7F, 'E', 'L', 'F', 0x00, 0x01};

        assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(html), "evil.png"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_INPUT));
        assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(html), "fake.pdf"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_INPUT));
        assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(binary), "malware.txt"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_INPUT));

        try (Stream<Path> files = Files.walk(dir)) {
            assertThat(files.filter(Files::isRegularFile).toList()).isEmpty();
        }
    }
}
