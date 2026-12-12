package com.project.template.common.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import com.project.template.common.exception.BusinessException;
import com.project.template.config.properties.AppProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalFileStorageTest {

    @Test
    void removesThePartialFileWhenTheUploadBreaksMidway(@TempDir Path dir) throws IOException {
        AppProperties app = mock(AppProperties.class);
        when(app.file()).thenReturn(new AppProperties.File(dir.toString(), List.of("txt")));
        LocalFileStorage storage = new LocalFileStorage(app);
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
}
